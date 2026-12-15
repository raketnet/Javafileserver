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
