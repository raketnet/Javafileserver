package dk.dc.riddler.postgres;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.core.processing.*;
import org.flywaydb.core.Flyway;

import java.io.IOException;
import java.sql.*;
import java.util.*;

/** Transactional CAS catalog. All writers take the same short-lived transaction lock. */
public final class PostgresSharedContentRepository implements SharedContentRepository, CleanedGenerationCatalog, SharedFilePageReader {
    private static final long MUTATION_LOCK = 0x524944444C455234L;
    private static final String RECEIPT = """
            SELECT o.*, b.blob_id,b.size_bytes,b.checksum
            FROM riddler_cas_operation o JOIN riddler_cas_blob b
              ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
            """;
    private static final String VISIBLE = RECEIPT + """
            JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id
              AND r.blob_id=b.blob_id
            """;
    private final HikariDataSource pool;
    private final CasTelemetry telemetry;
    private final Map<String,String> processors;

    public PostgresSharedContentRepository(String url, String user, String password) {
        this(url,user,password,CasTelemetry.NONE);
    }

    public PostgresSharedContentRepository(String url,String user,String password,CasTelemetry telemetry) {
        this(url,user,password,telemetry,Map.of());
    }

    /** Trusted startup policy; each new logical publication receives one job per revision. */
    public PostgresSharedContentRepository(String url,String user,String password,CasTelemetry telemetry,
                                           Map<String,String> processors) {
        this.telemetry=Objects.requireNonNull(telemetry);
        this.processors=Map.copyOf(processors);
        if(this.processors.size()>32) throw new IllegalArgumentException("Too many processors");
        for(var entry:this.processors.entrySet())
            new ProcessingJobId(new TenantId(new UUID(0,0)),new UUID(0,0),entry.getKey(),entry.getValue());
        var config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(10);
        config.setPoolName("riddler-cas");
        pool = new HikariDataSource(config);
        try {
            Flyway.configure().dataSource(pool).locations("classpath:db/migration").load().migrate();
        } catch (RuntimeException e) {
            pool.close();
            throw e;
        }
    }

    /** Borrowed worker port; valid only while this catalog remains open. */
    public ProcessingJobRepository processingJobs() {
        return new PostgresProcessingJobRepository(pool);
    }

    @FunctionalInterface private interface Work<T> {
        T run(Connection c) throws SQLException, IOException;
    }
    @FunctionalInterface private interface Mapper<T> {
        T map(ResultSet r) throws SQLException;
    }

    private Connection acquire() throws SQLException {
        long start=System.nanoTime();
        var outcome=CasTelemetry.Outcome.FAILURE;
        try {
            var connection=pool.getConnection();
            outcome=CasTelemetry.Outcome.SUCCESS;
            return connection;
        } finally {
            CasTelemetry.report(telemetry,CasTelemetry.Stage.DB_POOL_WAIT,outcome,start);
        }
    }

    private <T> T read(Work<T> work) throws IOException {
        long start=System.nanoTime();
        var outcome=CasTelemetry.Outcome.FAILURE;
        try (var c = acquire()) {
            T result=work.run(c);
            outcome=CasTelemetry.Outcome.SUCCESS;
            return result;
        } catch (SQLException e) {
            throw new StorageException("CAS read failed", e);
        } finally { CasTelemetry.report(telemetry,CasTelemetry.Stage.DB_READ,outcome,start); }
    }

    private <T> T mutate(Work<T> work) throws IOException {
        long start=System.nanoTime();
        var outcome=CasTelemetry.Outcome.FAILURE;
        try (var c = acquire()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try {
                long lockStart=System.nanoTime();
                var lockOutcome=CasTelemetry.Outcome.FAILURE;
                try (var lock = c.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                    lock.setLong(1, MUTATION_LOCK);
                    lock.execute();
                    lockOutcome=CasTelemetry.Outcome.SUCCESS;
                } finally { CasTelemetry.report(telemetry,CasTelemetry.Stage.DB_LOCK_WAIT,lockOutcome,lockStart); }
                T result = work.run(c);
                c.commit();
                outcome=CasTelemetry.Outcome.SUCCESS;
                return result;
            } catch (SQLException | IOException | RuntimeException | Error failure) {
                try { c.rollback(); } catch (SQLException e) { failure.addSuppressed(e); }
                throw failure;
            }
        } catch (SQLException e) {
            throw new StorageException("CAS mutation failed; outcome may be unknown", e);
        } finally { CasTelemetry.report(telemetry,CasTelemetry.Stage.DB_MUTATE,outcome,start); }
    }

    private static PreparedStatement statement(Connection c, String sql, Object... args) throws SQLException {
        var s = c.prepareStatement(sql);
        try {
            for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
            return s;
        } catch (SQLException | RuntimeException e) {
            try { s.close(); } catch (SQLException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }

    private static int update(Connection c, String sql, Object... args) throws SQLException {
        try (var s = statement(c, sql, args)) { return s.executeUpdate(); }
    }

    private static <T> List<T> query(Connection c, String sql, Mapper<T> mapper, Object... args)
            throws SQLException {
        try (var s = statement(c, sql, args); var r = s.executeQuery()) {
            var result = new ArrayList<T>();
            while (r.next()) result.add(mapper.map(r));
            return List.copyOf(result);
        }
    }

    private static void one(int count) throws StorageException {
        if (count != 1) throw new StorageException("Unexpected CAS transition count");
    }

    private static UUID uuid(ResultSet r, String field) throws SQLException {
        return r.getObject(field, UUID.class);
    }

    private static CandidateUpload upload(ResultSet r) throws SQLException {
        return new CandidateUpload(new TenantId(uuid(r,"tenant_id")), uuid(r,"operation_id"),
                uuid(r,"file_id"), new BlobId(uuid(r,"candidate_id")), r.getString("name"),
                r.getString("content_type"), r.getTimestamp("created_at").toInstant());
    }

    private static BlobReference reference(ResultSet r) throws SQLException {
        var descriptor = new BlobDescriptor(new BlobId(uuid(r,"blob_id")), r.getLong("size_bytes"),
                r.getString("checksum"));
        return new BlobReference(ContentKey.from(new TenantId(uuid(r,"tenant_id")), descriptor), descriptor);
    }

    private static SharedFileMetadata metadata(ResultSet r) throws SQLException {
        return upload(r).metadata(reference(r));
    }

    @Override public void reserve(CandidateUpload u) throws IOException {
        mutate(c -> {
            one(update(c, "INSERT INTO riddler_cas_blob(blob_id,tenant_id,state) VALUES (?,?,'CANDIDATE')",
                    u.candidateId().value(), u.tenant().value()));
            one(update(c, """
                    INSERT INTO riddler_cas_operation(operation_id,tenant_id,file_id,candidate_id,
                      name,content_type,created_at,state) VALUES (?,?,?,?,?,?,?,'PENDING')
                    """, u.operationId(),u.tenant().value(),u.fileId(),u.candidateId().value(),
                    u.name(),u.contentType(),Timestamp.from(u.createdAt())));
            return null;
        });
    }

    private Optional<CandidateUpload> pending(Connection c,TenantId tenant,UUID op) throws SQLException {
        return query(c,"SELECT * FROM riddler_cas_operation WHERE tenant_id=? AND operation_id=? AND state='PENDING'",
                PostgresSharedContentRepository::upload,tenant.value(),op).stream().findFirst();
    }

    @Override public Optional<CandidateUpload> pending(TenantId tenant,UUID op) throws IOException {
        return read(c -> pending(c,tenant,op));
    }

    @Override public Optional<SharedFileMetadata> publication(TenantId tenant,UUID op) throws IOException {
        return read(c -> query(c,RECEIPT+" WHERE o.tenant_id=? AND o.operation_id=? AND o.state='PUBLISHED'",
                PostgresSharedContentRepository::metadata,tenant.value(),op).stream().findFirst());
    }

    private Optional<BlobReference> active(Connection c,ContentKey key) throws SQLException {
        return query(c,"SELECT * FROM riddler_cas_active WHERE tenant_id=? AND checksum=? AND size_bytes=?",
                PostgresSharedContentRepository::reference,key.tenant().value(),key.checksum(),key.size())
                .stream().findFirst();
    }

    @Override public Optional<BlobReference> active(ContentKey key) throws IOException {
        return read(c -> active(c,key));
    }

    private CandidateUpload requireCandidate(Connection c,TenantId tenant,UUID op,BlobDescriptor candidate)
            throws SQLException,IOException {
        var u = pending(c,tenant,op).orElseThrow(() -> new StorageException("Missing pending reservation"));
        if (!u.candidateId().equals(candidate.id())) throw new StorageException("Candidate identity mismatch");
        return u;
    }

    private PublicationResult publish(Connection c,CandidateUpload u,BlobReference winner)
            throws SQLException,IOException {
        one(update(c,"UPDATE riddler_cas_operation SET state='PUBLISHED',published_blob_id=? WHERE tenant_id=? AND operation_id=? AND state='PENDING'",
                winner.blob().id().value(),u.tenant().value(),u.operationId()));
        one(update(c,"INSERT INTO riddler_cas_reference(tenant_id,file_id,blob_id) VALUES (?,?,?)",
                u.tenant().value(),u.fileId(),winner.blob().id().value()));
        for(var entry:processors.entrySet()) {
            one(update(c,"""
                    INSERT INTO riddler_processing_job(tenant_id,file_id,processor_id,revision,status,
                      created_at,updated_at,next_attempt_at)
                    SELECT ?,?,?,?,'PENDING',tick.now,tick.now,tick.now
                    FROM (SELECT clock_timestamp() AS now) tick
                    """,u.tenant().value(),u.fileId(),entry.getKey(),entry.getValue()));
        }
        return new PublicationResult.Published(u.metadata(winner));
    }

    @Override public PublicationResult publishNew(TenantId tenant,UUID op,BlobDescriptor candidate) throws IOException {
        return mutate(c -> {
            var u = requireCandidate(c,tenant,op,candidate);
            var key = ContentKey.from(tenant,candidate);
            if (active(c,key).isPresent()) return new PublicationResult.Retry();
            one(update(c,"UPDATE riddler_cas_blob SET state='ACTIVE',size_bytes=?,checksum=? WHERE tenant_id=? AND blob_id=? AND state='CANDIDATE'",
                    candidate.size(),candidate.checksum(),tenant.value(),candidate.id().value()));
            one(update(c,"INSERT INTO riddler_cas_active(tenant_id,checksum,size_bytes,blob_id) VALUES (?,?,?,?)",
                    tenant.value(),key.checksum(),key.size(),candidate.id().value()));
            return publish(c,u,new BlobReference(key,candidate));
        });
    }

    @Override public PublicationResult attachVerified(TenantId tenant,UUID op,BlobDescriptor candidate,
                                                       BlobReference expected) throws IOException {
        return mutate(c -> {
            var u = requireCandidate(c,tenant,op,candidate);
            var key = ContentKey.from(tenant,candidate);
            if (!key.equals(expected.key()) || candidate.id().equals(expected.blob().id()))
                throw new StorageException("Invalid verified attachment");
            if (!active(c,key).filter(expected::equals).isPresent()) return new PublicationResult.Retry();
            one(update(c,"UPDATE riddler_cas_blob SET state='RETIRED',size_bytes=?,checksum=? WHERE tenant_id=? AND blob_id=? AND state='CANDIDATE'",
                    candidate.size(),candidate.checksum(),tenant.value(),candidate.id().value()));
            return publish(c,u,expected);
        });
    }

    @Override public void abandon(TenantId tenant,UUID op) throws IOException {
        mutate(c -> {
            var pending = pending(c,tenant,op);
            if (pending.isPresent()) {
                one(update(c,"UPDATE riddler_cas_operation SET state='ABANDONED' WHERE tenant_id=? AND operation_id=? AND state='PENDING'",
                        tenant.value(),op));
                one(update(c,"UPDATE riddler_cas_blob SET state='RETIRED' WHERE tenant_id=? AND blob_id=? AND state='CANDIDATE'",
                        tenant.value(),pending.get().candidateId().value()));
            }
            return null;
        });
    }

    @Override public Optional<SharedFileMetadata> find(TenantId tenant,UUID file) throws IOException {
        return read(c -> query(c,VISIBLE+" WHERE o.state=\'PUBLISHED\' AND o.tenant_id=? AND o.file_id=?",
                PostgresSharedContentRepository::metadata,tenant.value(),file).stream().findFirst());
    }

    @Override public List<SharedFileMetadata> list(TenantId tenant,int limit,int offset) throws IOException {
        if (limit < 0 || offset < 0) throw new IllegalArgumentException("Invalid pagination");
        return read(c -> query(c,VISIBLE+" WHERE o.state=\'PUBLISHED\' AND o.tenant_id=? ORDER BY o.created_at DESC,o.file_id LIMIT ? OFFSET ?",
                PostgresSharedContentRepository::metadata,tenant.value(),limit,offset));
    }

    @Override public List<SharedFileMetadata> listAfter(TenantId tenant, FileCursor after, int limit) throws IOException {
        Objects.requireNonNull(tenant,"tenant");
        if(limit<1 || limit>10000) throw new IllegalArgumentException("Invalid cursor page size");
        String prefix=VISIBLE+" WHERE o.state='PUBLISHED' AND o.tenant_id=?";
        String suffix=" ORDER BY o.created_at DESC,o.file_id LIMIT ?";
        if(after==null) return read(c -> query(c,prefix+suffix,
                PostgresSharedContentRepository::metadata,tenant.value(),limit));
        var timestamp=Timestamp.from(after.createdAt());
        return read(c -> query(c,prefix+
                " AND o.created_at<=? AND (o.created_at<? OR o.file_id>?)"+suffix,
                PostgresSharedContentRepository::metadata,tenant.value(),timestamp,timestamp,after.fileId(),limit));
    }

    @Override public boolean detach(TenantId tenant,UUID file) throws IOException {
        return mutate(c -> {
            var removed = query(c,"DELETE FROM riddler_cas_reference WHERE tenant_id=? AND file_id=? RETURNING blob_id",
                    r -> uuid(r,"blob_id"),tenant.value(),file);
            if (removed.isEmpty()) return false;
            UUID blob = removed.getFirst();
            int retired = update(c,"""
                    DELETE FROM riddler_cas_active a WHERE a.tenant_id=? AND a.blob_id=?
                    AND NOT EXISTS (SELECT 1 FROM riddler_cas_reference r
                      WHERE r.tenant_id=a.tenant_id AND r.blob_id=a.blob_id)
                    """,tenant.value(),blob);
            if (retired == 1) one(update(c,"UPDATE riddler_cas_blob SET state='RETIRED' WHERE tenant_id=? AND blob_id=? AND state='ACTIVE'",
                    tenant.value(),blob));
            return true;
        });
    }

    @Override public List<CandidateUpload> pendingUploads(TenantId tenant) throws IOException {
        return read(c -> query(c,"SELECT * FROM riddler_cas_operation WHERE tenant_id=? AND state='PENDING' ORDER BY operation_id",
                PostgresSharedContentRepository::upload,tenant.value()));
    }

    @Override public List<CandidateUpload> pendingPage(TenantId tenant,UUID after,int limit) throws IOException {
        if(limit<1) throw new IllegalArgumentException("Invalid pending page size");
        return read(c -> {
            String prefix="SELECT * FROM riddler_cas_operation WHERE tenant_id=? AND state='PENDING'";
            String suffix=" ORDER BY operation_id LIMIT ?";
            return after==null
                    ? query(c,prefix+suffix,PostgresSharedContentRepository::upload,tenant.value(),limit)
                    : query(c,prefix+" AND operation_id>?"+suffix,PostgresSharedContentRepository::upload,tenant.value(),after,limit);
        });
    }

    @Override public List<BlobCleanup> pendingCleanups(TenantId tenant) throws IOException {
        return read(c -> query(c,"SELECT blob_id FROM riddler_cas_blob WHERE tenant_id=? AND state='RETIRED' ORDER BY blob_id",
                r -> new BlobCleanup(tenant,new BlobId(uuid(r,"blob_id"))),tenant.value()));
    }

    @Override public List<BlobCleanup> cleanupPage(TenantId tenant,BlobId after,int limit) throws IOException {
        if (limit < 1) throw new IllegalArgumentException("Invalid cleanup page size");
        return read(c -> {
            String prefix = "SELECT blob_id FROM riddler_cas_blob WHERE tenant_id=? AND state='RETIRED'";
            String suffix = " ORDER BY blob_id LIMIT ?";
            Mapper<BlobCleanup> mapper = r -> new BlobCleanup(tenant,new BlobId(uuid(r,"blob_id")));
            return after == null ? query(c,prefix+suffix,mapper,tenant.value(),limit)
                    : query(c,prefix+" AND blob_id>?"+suffix,mapper,tenant.value(),after.value(),limit);
        });
    }

    @Override public List<BlobCleanup> cleanedPage(TenantId tenant,BlobId after,int limit) throws IOException {
        if(limit<1 || limit>10000) throw new IllegalArgumentException("Invalid reconciliation page size");
        return read(c -> {
            String prefix="SELECT blob_id FROM riddler_cas_blob WHERE tenant_id=? AND state='CLEANED'";
            String suffix=" ORDER BY blob_id LIMIT ?";
            Mapper<BlobCleanup> mapper=r -> new BlobCleanup(tenant,new BlobId(uuid(r,"blob_id")));
            return after==null ? query(c,prefix+suffix,mapper,tenant.value(),limit)
                    : query(c,prefix+" AND blob_id>?"+suffix,mapper,tenant.value(),after.value(),limit);
        });
    }

    @Override public void completeCleanup(BlobCleanup cleanup) throws IOException {
        mutate(c -> {
            var states = query(c,"SELECT state FROM riddler_cas_blob WHERE tenant_id=? AND blob_id=?",
                    r -> r.getString(1),cleanup.tenant().value(),cleanup.blobId().value());
            if (states.isEmpty()) throw new StorageException("Unknown cleanup identity");
            if ("CLEANED".equals(states.getFirst())) return null;
            if (!"RETIRED".equals(states.getFirst())) throw new StorageException("Blob is not retired");
            one(update(c,"UPDATE riddler_cas_blob SET state='CLEANED' WHERE tenant_id=? AND blob_id=? AND state='RETIRED'",
                    cleanup.tenant().value(),cleanup.blobId().value()));
            return null;
        });
    }

    @Override public void close() { pool.close(); }
}
