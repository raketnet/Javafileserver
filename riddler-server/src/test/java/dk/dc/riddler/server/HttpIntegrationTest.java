package dk.dc.riddler.server;

import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.server.lifecycle.ServerLifecycle;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class HttpIntegrationTest {
    @TempDir Path root;

    @Test void fileLifecycleAndErrors() throws Exception {
        var config = new ServerConfig(0, 3, "filesystem",
                new StorageConfiguration(Map.of("STORAGE_PATH", root.toString(), "MAX_UPLOAD_BYTES", "3")), dk.dc.riddler.server.config.SecuritySettings.developmentOnly());
        var registry = StorageRegistry.discover(getClass().getClassLoader());
        assertTrue(registry.ids().containsAll(java.util.Set.of("filesystem", "postgres", "composed", "cas")));
        try (var server = ServerLifecycle.start(config, registry);
             var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + server.port();
            assertEquals(200, get(client, base + "/health/ready").statusCode());
            var upload = upload(client, base, "abc");
            assertEquals(201, upload.statusCode(), upload.body());
            String file = base + upload.headers().firstValue("Location").orElseThrow();
            assertEquals("abc", get(client, file).body());
            assertEquals(200, get(client, file + "/metadata").statusCode());
            assertEquals(413, upload(client, base, "abcd").statusCode());
            assertEquals(400, get(client, base + "/api/v1/files/not-a-uuid").statusCode());
            var deleted = client.send(HttpRequest.newBuilder(URI.create(file)).DELETE().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(204, deleted.statusCode());
            assertEquals(404, get(client, file).statusCode());
        }
    }

    @Test void composedRuntimePersistsAcrossRestart() throws Exception {
        try (var db = new org.testcontainers.containers.PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var settings = new StorageConfiguration(Map.of(
                    "STORAGE_PATH", root.toString(), "MAX_UPLOAD_BYTES", "3",
                    "DB_URL", db.getJdbcUrl(), "DB_USER", db.getUsername(),
                    "DB_PASSWORD", db.getPassword(), "COMPOSED_SINGLE_HOST", "true"));
            var config = new ServerConfig(0, 3, "composed", settings, dk.dc.riddler.server.config.SecuritySettings.developmentOnly());
            var registry = StorageRegistry.discover(getClass().getClassLoader());
            assertThrows(java.io.IOException.class, () -> ServerLifecycle.start(config, registry));
            dk.dc.riddler.composed.ComposedStorageProvider.initialize(settings);
            String location;
            try (var server = ServerLifecycle.start(config, registry);
                 var client = HttpClient.newHttpClient()) {
                String base = "http://localhost:" + server.port();
                assertEquals(200, get(client, base + "/health/ready").statusCode());
                var response = upload(client, base, "abc");
                assertEquals(201, response.statusCode(), response.body());
                location = response.headers().firstValue("Location").orElseThrow();
                assertEquals(413, upload(client, base, "abcd").statusCode());
            }
            try (var server = ServerLifecycle.start(config, registry);
                 var client = HttpClient.newHttpClient()) {
                String file = "http://localhost:" + server.port() + location;
                assertEquals("abc", get(client, file).body());
                assertEquals(200, get(client, file + "/metadata").statusCode());
                assertEquals(204, client.send(HttpRequest.newBuilder(URI.create(file)).DELETE().build(),
                        HttpResponse.BodyHandlers.ofString()).statusCode());
                assertEquals(404, get(client, file).statusCode());
            }
        }
    }

    @Test void casRuntimeDeduplicatesAndSurvivesRestart() throws Exception {
        try (var db = new org.testcontainers.containers.PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var settings = new StorageConfiguration(Map.of(
                    "STORAGE_PATH",root.toString(),"MAX_UPLOAD_BYTES","3",
                    "DB_URL",db.getJdbcUrl(),"DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),
                    "CAS_SINGLE_HOST","true","CAS_TENANT_ID",java.util.UUID.randomUUID().toString(),
                    "CAS_GC_INTERVAL_MS","20","CAS_GC_BATCH_SIZE","1"));
            var config = new ServerConfig(0,3,"cas",settings, dk.dc.riddler.server.config.SecuritySettings.developmentOnly());
            var registry = StorageRegistry.discover(getClass().getClassLoader());
            assertThrows(java.io.IOException.class,()->ServerLifecycle.start(config,registry));
            dk.dc.riddler.composed.CasStorageProvider.initialize(settings);
            String first,second;
            try (var server = ServerLifecycle.start(config,registry); var client = HttpClient.newHttpClient()) {
                String base="http://localhost:"+server.port();
                assertEquals(200,get(client,base+"/health/ready").statusCode());
                var a=upload(client,base,"abc"); var b=upload(client,base,"abc");
                assertEquals(201,a.statusCode(),a.body());
                assertEquals(201,b.statusCode(),b.body());
                first=a.headers().firstValue("Location").orElseThrow();
                second=b.headers().firstValue("Location").orElseThrow();
                assertNotEquals(first,second);
                assertEquals(413,upload(client,base,"abcd").statusCode());
                awaitBlobCount(1);
                assertEquals(204,client.send(HttpRequest.newBuilder(URI.create(base+first)).DELETE().build(),
                        HttpResponse.BodyHandlers.ofString()).statusCode());
                assertEquals(404,get(client,base+first).statusCode());
                assertEquals("abc",get(client,base+second).body());
            }
            try (var server=ServerLifecycle.start(config,registry); var client=HttpClient.newHttpClient()) {
                String base="http://localhost:"+server.port();
                assertEquals("abc",get(client,base+second).body());
                assertEquals(200,get(client,base+second+"/metadata").statusCode());
                assertEquals(204,client.send(HttpRequest.newBuilder(URI.create(base+second)).DELETE().build(),
                        HttpResponse.BodyHandlers.ofString()).statusCode());
                awaitBlobCount(0);
                assertEquals(404,get(client,base+second).statusCode());
            }
        }
    }

    @Test void casMetricsAndDatabaseConnectionsAreReleasedAcrossRestarts() throws Exception {
        try (var db = new org.testcontainers.containers.PostgreSQLContainer<>("postgres:17")) {
            db.start();
            int metricsPort;
            try (var socket = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
                metricsPort = socket.getLocalPort();
            }
            var settings = new StorageConfiguration(Map.of(
                    "STORAGE_PATH", root.toString(), "MAX_UPLOAD_BYTES", "3",
                    "DB_URL", db.getJdbcUrl(), "DB_USER", db.getUsername(),
                    "DB_PASSWORD", db.getPassword(), "CAS_SINGLE_HOST", "true",
                    "CAS_TENANT_ID", java.util.UUID.randomUUID().toString(),
                    "CAS_METRICS_PORT", Integer.toString(metricsPort)));
            var config = new ServerConfig(0, 3, "cas", settings,
                    dk.dc.riddler.server.config.SecuritySettings.developmentOnly());
            var registry = StorageRegistry.discover(getClass().getClassLoader());
            dk.dc.riddler.composed.CasStorageProvider.initialize(settings);
            try (var observer = java.sql.DriverManager.getConnection(
                    db.getJdbcUrl(), db.getUsername(), db.getPassword());
                 var client = HttpClient.newHttpClient()) {
                int baseline = databaseSessions(observer);
                String location = null;
                String metrics = "http://127.0.0.1:" + metricsPort + "/metrics";
                for (int cycle = 0; cycle < 3; cycle++) {
                    var existingThreads = Thread.getAllStackTraces().keySet();
                    java.util.List<Thread> ownedWorkers;
                    try (var server = ServerLifecycle.start(config, registry)) {
                        String base = "http://127.0.0.1:" + server.port();
                        assertEquals(200, get(client, base + "/health/ready").statusCode());
                        if (location == null) {
                            var response = upload(client, base, "abc");
                            assertEquals(201, response.statusCode());
                            location = response.headers().firstValue("Location").orElseThrow();
                        }
                        assertEquals("abc", get(client, base + location).body());
                        var scrape = get(client, metrics);
                        assertEquals(200, scrape.statusCode());
                        assertTrue(scrape.body().contains("jvm_memory_used_bytes"));
                        assertTrue(scrape.body().contains("riddler_http_request_duration_seconds"));
                        ownedWorkers = Thread.getAllStackTraces().keySet().stream()
                                .filter(thread -> !existingThreads.contains(thread))
                                .filter(thread -> thread.getName().equals("riddler-cas-gc"))
                                .toList();
                        assertEquals(1, ownedWorkers.size(), "Expected one local CAS cleanup worker");
                    }
                    for (var worker : ownedWorkers) {
                        worker.join(5000);
                        assertFalse(worker.isAlive(), "CAS cleanup worker retained after shutdown");
                    }
                    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                    int sessions;
                    do {
                        sessions = databaseSessions(observer);
                        if (sessions <= baseline) break;
                        Thread.sleep(25);
                    } while (System.nanoTime() < deadline);
                    assertTrue(sessions <= baseline, "Database sessions retained after shutdown");
                    assertThrows(java.io.IOException.class, () -> {
                        try (var socket = new java.net.Socket()) {
                            socket.connect(new java.net.InetSocketAddress("127.0.0.1", metricsPort), 1000);
                        }
                    }, "Metrics listener remained open");
                }
            }
        }
    }

    private int databaseSessions(java.sql.Connection observer) throws Exception {
        try (var statement = observer.createStatement();
             var rows = statement.executeQuery(
                     "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND pid <> pg_backend_pid()")) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    private void awaitBlobCount(long expected) throws Exception {
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        long count;
        do {
            try (var files=java.nio.file.Files.list(root)) {
                count=files.filter(p->p.getFileName().toString().endsWith(".blob")).count();
            }
            if(count==expected) return;
            Thread.sleep(25);
        } while(System.nanoTime()<deadline);
        assertEquals(expected,count);
    }

    private HttpResponse<String> get(HttpClient client, String url) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> upload(HttpClient client, String base, String content) throws Exception {
        String body = "--riddler\r\nContent-Disposition: form-data; name=\"file\"; filename=\"test.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n" + content + "\r\n--riddler--\r\n";
        return client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/files"))
                .header("Content-Type", "multipart/form-data; boundary=riddler")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
