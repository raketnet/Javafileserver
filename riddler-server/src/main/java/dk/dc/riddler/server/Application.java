package dk.dc.riddler.server;

import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.server.lifecycle.ServerLifecycle;
import dk.dc.riddler.spi.StorageRegistry;

public final class Application {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Application.class);
    private Application() {}

    public static void main(String[] args) throws Exception {
        var config = ServerConfig.fromEnvironment(System.getenv());
        var registry = StorageRegistry.discover(Application.class.getClassLoader());
        var server = ServerLifecycle.start(config, registry);
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    LOG.info("Riddler shutdown started");
                    server.close();
                    LOG.info("Riddler shutdown completed");
                } catch (Exception e) {
                    LOG.error("Riddler shutdown failed (details suppressed)");
                }
            }, "riddler-shutdown"));
            LOG.info("Riddler startup completed; listening on loopback port {}", server.port());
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
