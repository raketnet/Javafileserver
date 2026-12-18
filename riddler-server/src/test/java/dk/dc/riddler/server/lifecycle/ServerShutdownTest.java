package dk.dc.riddler.server.lifecycle;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.server.config.SecuritySettings;
import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageProvider;
import dk.dc.riddler.spi.StorageRegistry;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerShutdownTest {
    @Test
    void failedHttpCleanupRetainsStorageOwnership() {
        var closes = new AtomicInteger();
        var startup = new IllegalStateException("Startup failed");
        var stop = new IllegalStateException("HTTP stop failed");
        ServerLifecycle.cleanupFailedStartup(() -> { throw stop; },
                closeTrackingStorage(closes, false), startup);
        assertEquals(0, closes.get());
        assertArrayEquals(new Throwable[]{stop}, startup.getSuppressed());
    }

    @Test
    void failedStorageCleanupPreservesStartupFailure() {
        var closes = new AtomicInteger();
        var startup = new IllegalStateException("Startup failed");
        ServerLifecycle.cleanupFailedStartup(() -> {}, closeTrackingStorage(closes, true), startup);
        assertEquals(1, closes.get());
        assertEquals(1, startup.getSuppressed().length);
        assertInstanceOf(java.io.IOException.class, startup.getSuppressed()[0]);
    }

    @Test
    void failedStartupClosesStorage() throws Exception {
        var closes = new AtomicInteger();
        var storage = closeTrackingStorage(closes, false);
        try (var occupied = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            var config = new ServerConfig(occupied.getLocalPort(), 1024, "test",
                    new StorageConfiguration(Map.of()), SecuritySettings.developmentOnly());
            assertThrows(Exception.class, () -> ServerLifecycle.start(config, registryFor(storage)));
            assertEquals(1, closes.get(), "Failed startup must release storage");
        }
    }

    @Test
    void failedStorageCloseCanBeRetried() throws Exception {
        var closes = new AtomicInteger();
        var config = new ServerConfig(0, 1024, "test",
                new StorageConfiguration(Map.of()), SecuritySettings.developmentOnly());
        try (var server = ServerLifecycle.start(config, registryFor(closeTrackingStorage(closes, true)))) {
            assertThrows(java.io.IOException.class, server::close);
            assertEquals(1, closes.get());
            server.close();
            server.close();
            assertEquals(2, closes.get(), "Successful retry must make subsequent close idempotent");
        }
    }

    private static FileStorage closeTrackingStorage(AtomicInteger closes, boolean failFirst) {
        return (FileStorage) Proxy.newProxyInstance(
                FileStorage.class.getClassLoader(), new Class<?>[]{FileStorage.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("close")) throw new AssertionError(method.getName());
                    if (closes.incrementAndGet() == 1 && failFirst)
                        throw new java.io.IOException("Simulated storage drain failure");
                    return null;
                });
    }

    private static StorageRegistry registryFor(FileStorage storage) {
        return new StorageRegistry(List.of(new StorageProvider() {
            public String id() { return "test"; }
            public FileStorage open(StorageConfiguration configuration) { return storage; }
        }));
    }

    @Test
    void shutdownDoesNotCloseStorageDuringActiveRequest() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var shutdownStarted = new CountDownLatch(1);
        var inStorage = new AtomicBoolean();
        var prematureClose = new AtomicBoolean();
        var closes = new AtomicInteger();
        var storage = (FileStorage) Proxy.newProxyInstance(
                FileStorage.class.getClassLoader(), new Class<?>[]{FileStorage.class},
                (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "list" -> {
                            inStorage.set(true);
                            entered.countDown();
                            try {
                                if (!release.await(10, TimeUnit.SECONDS))
                                    throw new java.io.IOException("Test release timed out");
                                yield List.of();
                            } finally {
                                inStorage.set(false);
                            }
                        }
                        case "close" -> {
                            if (inStorage.get()) prematureClose.set(true);
                            closes.incrementAndGet();
                            yield null;
                        }
                        default -> throw new AssertionError(method.getName());
                    };
                });
        var registry = new StorageRegistry(List.of(new StorageProvider() {
            public String id() { return "test"; }
            public FileStorage open(StorageConfiguration configuration) { return storage; }
        }));
        var config = new ServerConfig(0, 1024, "test",
                new StorageConfiguration(Map.of()), SecuritySettings.developmentOnly());
        try (var server = ServerLifecycle.start(config, registry);
             var client = HttpClient.newHttpClient();
             var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            try {
                var response = client.sendAsync(HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + server.port() + "/api/v1/files"))
                        .timeout(java.time.Duration.ofSeconds(15)).GET().build(),
                        HttpResponse.BodyHandlers.discarding());
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                var shutdown = executor.submit(() -> {
                    shutdownStarted.countDown();
                    server.close();
                    return null;
                });
                assertTrue(shutdownStarted.await(5, TimeUnit.SECONDS));
                release.countDown();
                shutdown.get(15, TimeUnit.SECONDS);
                assertFalse(prematureClose.get(), "Storage closed while a request was using it");
                assertEquals(1, closes.get());
                server.close();
                assertEquals(1, closes.get(), "Repeated close must be idempotent");
                // Shutdown may close the transport; this test asserts resource ordering.
                response.handle((result, failure) -> null).get(5, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
        }
    }
}
