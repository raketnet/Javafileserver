package dk.dc.riddler.server;

import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.server.lifecycle.ServerLifecycle;
import dk.dc.riddler.spi.StorageRegistry;

public final class Application {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Application.class);
    private Application() {}

    private static void configureJul() throws java.io.IOException {
        if (System.getProperty("java.util.logging.config.file") != null
                || System.getProperty("java.util.logging.config.class") != null) return;
        try (var input = Application.class.getResourceAsStream("/riddler-logging.properties")) {
            if (input == null) throw new java.io.IOException("Missing bundled logging configuration");
            java.util.logging.LogManager.getLogManager().readConfiguration(input);
        }
    }

    public static void main(String[] args) {
        try {
            start();
        } catch (Exception failure) {
            LOG.error("Riddler startup failed (details suppressed)");
            System.exit(1);
        }
    }

    private static void start() throws Exception {
        configureJul();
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
