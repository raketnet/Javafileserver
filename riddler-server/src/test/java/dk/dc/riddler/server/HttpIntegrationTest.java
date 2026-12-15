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
                new StorageConfiguration(Map.of("STORAGE_PATH", root.toString(), "MAX_UPLOAD_BYTES", "3")));
        var registry = StorageRegistry.discover(getClass().getClassLoader());
        assertTrue(registry.ids().containsAll(java.util.Set.of("filesystem", "postgres", "composed")));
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
            var config = new ServerConfig(0, 3, "composed", settings);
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
