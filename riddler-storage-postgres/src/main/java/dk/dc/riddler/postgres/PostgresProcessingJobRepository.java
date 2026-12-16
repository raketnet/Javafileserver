package dk.dc.riddler.postgres;

import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.StorageException;
import javax.sql.DataSource;
import java.io.IOException;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Worker-facing job catalog. Borrows connections; does not own the data source. */
public final class PostgresProcessingJobRepository implements ProcessingJobRepository {
    private final DataSource source;
    public PostgresProcessingJobRepository(DataSource source) {
        this.source=Objects.requireNonNull(source);
    }

    private static final String ELIGIBLE="""
            ((status IN ('PENDING','RETRY') AND next_attempt_at <= clock_timestamp())
             OR (status='RUNNING' AND lease_until <= clock_timestamp()))
            """;
    private static final String ID="tenant_id=? AND file_id=? AND processor_id=? AND revision=?";
    private static final String OWNED=ID+" AND status='RUNNING' AND attempt_id=? AND attempts=? AND lease_until>clock_timestamp()";

    @FunctionalInterface private interface Work<T>{T run(Connection c)throws SQLException;}
    private <T> T transaction(Work<T> work)throws IOException{
        try(var c=source.getConnection()){
            c.setAutoCommit(false);
            try {
                T value=work.run(c);
                c.commit();
                return value;
            }catch(SQLException|RuntimeException|Error e){
                try{c.rollback();}catch(SQLException cleanup){e.addSuppressed(cleanup);}
                throw e;
            }
        }catch(SQLException e){throw new StorageException("Processing catalog operation failed; outcome may be unknown",e);}
    }

    private static PreparedStatement statement(Connection c,String sql,Object... values)throws SQLException{
        var s=c.prepareStatement(sql);
        try{
            for(int i=0;i<values.length;i++)s.setObject(i+1,values[i]);
            return s;
        }catch(SQLException|RuntimeException e){
            try{s.close();}catch(SQLException cleanup){e.addSuppressed(cleanup);}
            throw e;
        }
    }

    private static Object[] identity(ProcessingJobId id){
        return new Object[]{id.tenant().value(),id.fileId(),id.processorId(),id.revision()};
    }
    private static Object[] concat(Object[] a,Object... b){
        var result=Arrays.copyOf(a,a.length+b.length);
        System.arraycopy(b,0,result,a.length,b.length);
        return result;
    }
    private static Object[] owned(ProcessingClaim claim){
        return concat(identity(claim.jobId()),claim.attemptId(),claim.attempt());
    }
    private static ProcessingJobId id(ResultSet r)throws SQLException{
        return new ProcessingJobId(new TenantId(r.getObject("tenant_id",UUID.class)),
                r.getObject("file_id",UUID.class),r.getString("processor_id"),r.getString("revision"));
    }
    private static Instant instant(ResultSet r,String column)throws SQLException{
        var value=r.getTimestamp(column);
        return value==null?null:value.toInstant();
    }
    private static ProcessingClaim claim(ResultSet r)throws SQLException{
        return new ProcessingClaim(id(r),r.getObject("attempt_id",UUID.class),
                r.getInt("attempts"),instant(r,"lease_until"));
    }
    private static void limits(int limit,int maxAttempts,Duration duration,boolean allowZero){
        if(limit<1||limit>100||maxAttempts<1||maxAttempts>100
                ||duration.isNegative()||(!allowZero&&duration.toMillis()<1)
                ||duration.compareTo(Duration.ofHours(1))>0)
            throw new IllegalArgumentException("Invalid processing limits");
    }

    @Override public List<ProcessingClaim> claim(TenantId tenant,String processor,String revision,
                                                int limit,int maxAttempts,Duration lease)throws IOException{
        limits(limit,maxAttempts,lease,false);
        new ProcessingJobId(tenant,new UUID(0,0),processor,revision);
        return transaction(c->{
            // Bounded exhaustion cleanup, even after a worker crashes on its final attempt.
            String exhausted="""
                WITH due AS (
                  SELECT tenant_id,file_id,processor_id,revision FROM riddler_processing_job
                  WHERE tenant_id=? AND processor_id=? AND revision=? AND attempts>=? AND
                """+ELIGIBLE+"""
                  ORDER BY file_id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                UPDATE riddler_processing_job j SET status='FAILED',updated_at=greatest(j.updated_at,clock_timestamp()),
                  next_attempt_at=NULL,attempt_id=NULL,lease_until=NULL
                FROM due d WHERE (j.tenant_id,j.file_id,j.processor_id,j.revision)=
                  (d.tenant_id,d.file_id,d.processor_id,d.revision)
                """;
            try(var s=statement(c,exhausted,tenant.value(),processor,revision,maxAttempts,limit)){s.executeUpdate();}
            String sql="""
                WITH due AS (
                  SELECT tenant_id,file_id,processor_id,revision FROM riddler_processing_job
                  WHERE tenant_id=? AND processor_id=? AND revision=? AND attempts<? AND
                """+ELIGIBLE+"""
                  ORDER BY coalesce(next_attempt_at,lease_until),file_id LIMIT ? FOR UPDATE SKIP LOCKED
                ), tick AS (SELECT clock_timestamp() AS now)
                UPDATE riddler_processing_job j SET status='RUNNING',attempts=j.attempts+1,
                  attempt_id=gen_random_uuid(),updated_at=greatest(j.updated_at,tick.now),
                  lease_until=greatest(j.updated_at,tick.now)+(? * interval '1 millisecond'),next_attempt_at=NULL
                FROM due d,tick WHERE (j.tenant_id,j.file_id,j.processor_id,j.revision)=
                  (d.tenant_id,d.file_id,d.processor_id,d.revision) RETURNING j.*
                """;
            try(var s=statement(c,sql,tenant.value(),processor,revision,maxAttempts,limit,lease.toMillis());
                var r=s.executeQuery()){
                var result=new ArrayList<ProcessingClaim>();
                while(r.next())result.add(claim(r));
                return List.copyOf(result);
            }
        });
    }

    @Override public boolean complete(ProcessingClaim claim,ProcessingResult result)throws IOException{
        if(!claim.jobId().equals(result.jobId()))throw new IllegalArgumentException("Result identity mismatch");
        return transaction(c->{
            // Build JSON via PostgreSQL parameterized arrays; no custom JSON escaping.
            String sql="""
                UPDATE riddler_processing_job SET status='COMPLETED',updated_at=greatest(updated_at,clock_timestamp()),
                attempt_id=NULL,lease_until=NULL,engine_version=?,observed_at=?,verdict=?,
                attributes=jsonb_object(?::text[],?::text[]) WHERE
                """+OWNED;
            var keys=result.attributes().keySet().toArray(String[]::new);
            var values=Arrays.stream(keys).map(result.attributes()::get).toArray(String[]::new);
            var ka=c.createArrayOf("text",keys);
            try{
                var va=c.createArrayOf("text",values);
                try(var s=statement(c,sql,concat(new Object[]{result.engineVersion(),Timestamp.from(result.observedAt()),
                        result.verdict().name(),ka,va},owned(claim)))){return s.executeUpdate()==1;}
                finally{va.free();}
            }finally{ka.free();}
        });
    }

    @Override public boolean fail(ProcessingClaim claim,int maxAttempts,Duration delay)throws IOException{
        limits(1,maxAttempts,delay,true);
        boolean terminal=claim.attempt()>=maxAttempts;
        return transaction(c->{
            String sql="""
                UPDATE riddler_processing_job SET status=?,updated_at=greatest(updated_at,clock_timestamp()),
                attempt_id=NULL,lease_until=NULL,
                next_attempt_at=CASE WHEN ? THEN NULL ELSE greatest(updated_at,clock_timestamp())+
                    (? * interval '1 millisecond') END WHERE
                """+OWNED;
            try(var s=statement(c,sql,concat(new Object[]{terminal?"FAILED":"RETRY",terminal,delay.toMillis()},owned(claim)))){
                return s.executeUpdate()==1;
            }
        });
    }

    @Override public List<ProcessingJob> list(TenantId tenant,UUID fileId,int limit,int offset)throws IOException{
        if(limit<1||limit>100||offset<0)throw new IllegalArgumentException("Invalid pagination");
        return transaction(c->{
            try(var s=statement(c,"SELECT * FROM riddler_processing_job WHERE tenant_id=? AND file_id=? ORDER BY processor_id,revision LIMIT ? OFFSET ?",tenant.value(),fileId,limit,offset);
                var r=s.executeQuery()){
                var result=new ArrayList<ProcessingJob>();
                while(r.next()){
                    var status=ProcessingStatus.valueOf(r.getString("status"));
                    result.add(new ProcessingJob(id(r),status,r.getInt("attempts"),instant(r,"created_at"),
                            instant(r,"updated_at"),instant(r,"next_attempt_at"),status==ProcessingStatus.RUNNING?claim(r):null));
                }
                return List.copyOf(result);
            }
        });
    }

    @Override public Optional<ProcessingResult> result(ProcessingJobId id)throws IOException{
        return transaction(c->{
            // One statement/snapshot for both result and attributes.
            String sql="""
                SELECT j.engine_version,j.observed_at,j.verdict,a.key,a.value
                FROM riddler_processing_job j LEFT JOIN LATERAL jsonb_each_text(j.attributes) a ON true
                WHERE
                """+ID+" AND status='COMPLETED'";
            try(var s=statement(c,sql,identity(id));var r=s.executeQuery()){
                if(!r.next())return Optional.empty();
                String version=r.getString("engine_version");
                Instant observed=instant(r,"observed_at");
                var verdict=ProcessingResult.Verdict.valueOf(r.getString("verdict"));
                var attrs=new HashMap<String,String>();
                do{String key=r.getString("key");if(key!=null)attrs.put(key,r.getString("value"));}while(r.next());
                return Optional.of(new ProcessingResult(id,version,observed,verdict,attrs));
            }
        });
    }
}
