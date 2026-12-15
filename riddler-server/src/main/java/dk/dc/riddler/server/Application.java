package dk.dc.riddler.server;

import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.server.lifecycle.ServerLifecycle;
import dk.dc.riddler.spi.StorageRegistry;

public final class Application {
    private Application() {}

    public static void main(String[] args) throws Exception {
        var config = ServerConfig.fromEnvironment(System.getenv());
        var registry = StorageRegistry.discover(Application.class.getClassLoader());
        var server = ServerLifecycle.start(config, registry);
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    server.close();
                } catch (Exception e) {
                    org.slf4j.LoggerFactory.getLogger(Application.class).error("Shutdown failed", e);
                }
            }, "riddler-shutdown"));
        } catch (RuntimeException e) {
            try {
                server.close();
            } catch (Exception cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }
}
