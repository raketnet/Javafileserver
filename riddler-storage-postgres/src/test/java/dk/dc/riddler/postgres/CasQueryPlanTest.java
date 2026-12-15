package dk.dc.riddler.postgres;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import java.sql.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CasQueryPlanTest {
    @Test void catalogQueryPlansAndLockWaitDiagnostic() throws Exception {
        try(var db=new PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var tenant=new TenantId(UUID.randomUUID());
            try(var repo=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword());
                var c=DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword())) {
                // Seed through public transitions rather than bypassing catalog constraints.
                for(int i=0;i<100;i++) {
                    var u=new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                            "plan","text/plain",java.time.Instant.now());
                    repo.reserve(u);
                    if(i%2==0) repo.abandon(tenant,u.operationId());
                    else repo.publishNew(tenant,u.operationId(),new BlobDescriptor(u.candidateId(),i,
                            "a".repeat(64)));
                }
                try(var st=c.createStatement()) { st.execute("ANALYZE"); }
                plan(c,"cleanup","SELECT blob_id FROM riddler_cas_blob WHERE tenant_id=? AND state='RETIRED' ORDER BY blob_id LIMIT 10",tenant.value());
                plan(c,"pending","SELECT * FROM riddler_cas_operation WHERE tenant_id=? AND state='PENDING' ORDER BY operation_id LIMIT 10",tenant.value());
                plan(c,"list","SELECT o.file_id FROM riddler_cas_operation o JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=o.published_blob_id WHERE o.tenant_id=? AND o.state='PUBLISHED' ORDER BY o.created_at DESC,o.file_id LIMIT 10",tenant.value());
                assertEquals(50,repo.list(tenant,100,0).size());
                assertEquals(50,repo.pendingCleanups(tenant).size());
                try(var st=c.createStatement(); var rows=st.executeQuery("SELECT count(*) FROM pg_locks WHERE locktype='advisory' AND NOT granted")) {
                    assertTrue(rows.next());
                    System.out.println("CAS advisory waiters at idle: "+rows.getLong(1));
                }
            }
        }
    }

    private static void plan(Connection c,String name,String sql,UUID tenant) throws SQLException {
        try(var st=c.prepareStatement("EXPLAIN (ANALYZE, BUFFERS, FORMAT TEXT) "+sql)) {
            st.setObject(1,tenant);
            try(var rows=st.executeQuery()) {
                var out=new StringBuilder("CAS PLAN "+name+"\n");
                while(rows.next()) out.append(rows.getString(1)).append('\n');
                System.out.print(out);
                assertTrue(out.toString().contains("Execution Time"));
            }
        }
    }
}
