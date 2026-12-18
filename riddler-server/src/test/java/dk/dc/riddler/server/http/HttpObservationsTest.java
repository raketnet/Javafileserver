package dk.dc.riddler.server.http;

import dk.dc.riddler.core.HttpTelemetry;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HttpObservationsTest {
    private record Observation(HttpTelemetry.Operation operation,
                               HttpTelemetry.Status status, long nanos) {}

    @Test
    void balancesRequestsAndUsesBoundedCategoriesForSuccessAndErrors() throws Exception {
        var active = new AtomicInteger();
        var completed = new LinkedBlockingQueue<Observation>();
        HttpTelemetry telemetry = new HttpTelemetry() {
            public void started() { active.incrementAndGet(); }
            public void completed(Operation operation, Status status, long nanos) {
                active.decrementAndGet();
                completed.add(new Observation(operation, status, nanos));
            }
        };
        var app = Javalin.create(c -> {
            HttpObservations.register(c, telemetry);
            c.routes.get("/api/v1/files/{id}", ctx -> ctx.result("ok"));
            c.routes.get("/api/v1/files/{id}/metadata", ctx -> {
                throw new IllegalArgumentException("invalid");
            });
            c.routes.get("/api/v1/files", ctx -> {
                throw new IllegalStateException("failure");
            });
            new ExceptionMapper().register(c);
        });
        app.start("127.0.0.1", 0);
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://127.0.0.1:" + app.port();
            assertRequest(client, base + "/api/v1/files/unique-id", 200,
                    HttpTelemetry.Operation.DOWNLOAD, HttpTelemetry.Status.SUCCESS, completed, active);
            assertRequest(client, base + "/api/v1/files/unique-id/metadata", 400,
                    HttpTelemetry.Operation.METADATA, HttpTelemetry.Status.CLIENT_ERROR, completed, active);
            assertRequest(client, base + "/api/v1/files", 500,
                    HttpTelemetry.Operation.LIST, HttpTelemetry.Status.SERVER_ERROR, completed, active);
        } finally {
            app.stop();
        }
    }

    private static void assertRequest(HttpClient client, String url, int code,
                                      HttpTelemetry.Operation operation, HttpTelemetry.Status status,
                                      LinkedBlockingQueue<Observation> completed,
                                      AtomicInteger active) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).GET().build();
        assertEquals(code, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
        var observation = completed.poll(5, TimeUnit.SECONDS);
        assertNotNull(observation, "Missing completion observation");
        assertEquals(operation, observation.operation());
        assertEquals(status, observation.status());
        assertTrue(observation.nanos() >= 0);
        assertEquals(0, active.get());
        assertTrue(completed.isEmpty());
    }

    @Test
    void concurrentRequestsRemainActiveUntilHandlersFinish() throws Exception {
        int count = 4;
        var active = new AtomicInteger();
        var entered = new java.util.concurrent.CountDownLatch(count);
        var release = new java.util.concurrent.CountDownLatch(1);
        var completed = new LinkedBlockingQueue<Observation>();
        HttpTelemetry telemetry = new HttpTelemetry() {
            public void started() { active.incrementAndGet(); }
            public void completed(Operation operation, Status status, long nanos) {
                active.decrementAndGet();
                completed.add(new Observation(operation, status, nanos));
            }
        };
        var app = Javalin.create(c -> {
            HttpObservations.register(c, telemetry);
            c.routes.get("/api/v1/files/{id}", ctx -> {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Test release timed out");
                }
                ctx.result("ok");
            });
        });
        app.start("127.0.0.1", 0);
        var client = HttpClient.newHttpClient();
        try {
            var requests = new java.util.ArrayList<java.util.concurrent.CompletableFuture<HttpResponse<Void>>>();
            for (int i = 0; i < count; i++) {
                var request = HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + app.port() + "/api/v1/files/" + i))
                        .timeout(java.time.Duration.ofSeconds(15)).GET().build();
                requests.add(client.sendAsync(request, HttpResponse.BodyHandlers.discarding()));
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS), "Handlers did not overlap");
            assertEquals(count, active.get());
            assertTrue(completed.isEmpty());
            release.countDown();
            for (var request : requests) {
                assertEquals(200, request.get(10, TimeUnit.SECONDS).statusCode());
            }
            for (int i = 0; i < count; i++) {
                var observation = completed.poll(5, TimeUnit.SECONDS);
                assertNotNull(observation);
                assertEquals(HttpTelemetry.Operation.DOWNLOAD, observation.operation());
                assertEquals(HttpTelemetry.Status.SUCCESS, observation.status());
            }
            assertEquals(0, active.get());
            assertTrue(completed.isEmpty());
        } finally {
            release.countDown();
            try { client.close(); } finally { app.stop(); }
        }
    }

    @Test
    void disconnectedClientDoesNotLeaveHandlerObservationActive() throws Exception {
        var active = new AtomicInteger();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var completed = new LinkedBlockingQueue<Observation>();
        HttpTelemetry telemetry = new HttpTelemetry() {
            public void started() { active.incrementAndGet(); }
            public void completed(Operation operation, Status status, long nanos) {
                active.decrementAndGet();
                completed.add(new Observation(operation, status, nanos));
            }
        };
        var app = Javalin.create(c -> {
            HttpObservations.register(c, telemetry);
            c.routes.get("/api/v1/files/{id}", ctx -> {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Test release timed out");
                }
                ctx.result("response");
            });
        });
        app.start("127.0.0.1", 0);
        try {
            try (var socket = new java.net.Socket("127.0.0.1", app.port())) {
                socket.setSoLinger(true, 0);
                socket.getOutputStream().write(
                        ("GET /api/v1/files/disconnected HTTP/1.1\r\n"
                        + "Host: localhost\r\nConnection: close\r\n\r\n")
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                assertEquals(1, active.get());
            }
            // Closing with zero linger resets the connection before the handler returns.
            // This measures handler completion, not successful delivery of the response.
            release.countDown();
            var observation = completed.poll(5, TimeUnit.SECONDS);
            assertNotNull(observation, "Disconnected request left an active observation");
            assertEquals(HttpTelemetry.Operation.DOWNLOAD, observation.operation());
            assertEquals(0, active.get());
            assertTrue(completed.isEmpty());
            try (var client = HttpClient.newHttpClient()) {
                assertRequest(client, "http://127.0.0.1:" + app.port() + "/api/v1/files/recovery",
                        200, HttpTelemetry.Operation.DOWNLOAD, HttpTelemetry.Status.SUCCESS,
                        completed, active);
            }
        } finally {
            release.countDown();
            app.stop();
        }
    }

    @Test
    void streamingResponsePreservesBytesAndCompletesObservation() throws Exception {
        byte[] payload = new byte[128 * 1024];
        new java.util.Random(42).nextBytes(payload);
        var active = new AtomicInteger();
        var completed = new LinkedBlockingQueue<Observation>();
        HttpTelemetry telemetry = new HttpTelemetry() {
            public void started() { active.incrementAndGet(); }
            public void completed(Operation operation, Status status, long nanos) {
                active.decrementAndGet();
                completed.add(new Observation(operation, status, nanos));
            }
        };
        var app = Javalin.create(c -> {
            HttpObservations.register(c, telemetry);
            c.routes.get("/api/v1/files/{id}", ctx ->
                    ctx.result(new java.io.ByteArrayInputStream(payload)));
        });
        app.start("127.0.0.1", 0);
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create(
                    "http://127.0.0.1:" + app.port() + "/api/v1/files/stream"))
                    .timeout(java.time.Duration.ofSeconds(10)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, response.statusCode());
            assertArrayEquals(payload, response.body());
            var observation = completed.poll(5, TimeUnit.SECONDS);
            assertNotNull(observation);
            assertEquals(HttpTelemetry.Operation.DOWNLOAD, observation.operation());
            assertEquals(HttpTelemetry.Status.SUCCESS, observation.status());
            assertEquals(0, active.get());
            assertTrue(completed.isEmpty());
        } finally { app.stop(); }
    }

    @Test
    void telemetryExceptionsDoNotChangeResponse() throws Exception {
        var starts = new AtomicInteger();
        var completions = new LinkedBlockingQueue<HttpTelemetry.Status>();
        HttpTelemetry telemetry = new HttpTelemetry() {
            public void started() {
                starts.incrementAndGet();
                throw new IllegalStateException("telemetry unavailable");
            }
            public void completed(Operation operation, Status status, long nanos) {
                completions.add(status);
                throw new IllegalStateException("telemetry unavailable");
            }
        };
        var app = Javalin.create(c -> {
            HttpObservations.register(c, telemetry);
            c.routes.get("/api/v1/files", ctx -> ctx.result("ok"));
            c.routes.get("/api/v1/files/{id}/metadata", ctx -> {
                throw new IllegalArgumentException("invalid");
            });
            new ExceptionMapper().register(c);
        });
        app.start("127.0.0.1", 0);
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://127.0.0.1:" + app.port();
            var success = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/files"))
                    .timeout(java.time.Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, success.statusCode());
            assertEquals("ok", success.body());
            assertEquals(HttpTelemetry.Status.SUCCESS, completions.poll(5, TimeUnit.SECONDS));
            var failure = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/files/test/metadata"))
                    .timeout(java.time.Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(400, failure.statusCode());
            assertEquals(HttpTelemetry.Status.CLIENT_ERROR, completions.poll(5, TimeUnit.SECONDS));
            assertEquals(2, starts.get());
            assertTrue(completions.isEmpty());
        } finally { app.stop(); }
    }

    @Test
    void unknownPathsNeverBecomeMetricCategories() {
        assertEquals(HttpTelemetry.Operation.OTHER, HttpObservations.operation("GET", "/secret/file"));
        assertEquals(HttpTelemetry.Operation.OTHER, HttpObservations.operation("GET", null));
    }
}
