package dk.dc.riddler.composed;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Supplier;

/** Optional local-only diagnostics listener, independent of the public API. */
final class MetricsEndpoint implements AutoCloseable {
    private final HttpServer server;
    private boolean closed;
    private MetricsEndpoint(HttpServer server) { this.server=server; }

    static MetricsEndpoint start(int port,Supplier<String> scrape) throws IOException {
        Objects.requireNonNull(scrape);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),8);
        try {
            server.createContext("/metrics",exchange->{
                try(exchange) {
                    if(!"/metrics".equals(exchange.getRequestURI().getPath())) {
                        exchange.sendResponseHeaders(404,-1);
                        return;
                    }
                    if(!"GET".equals(exchange.getRequestMethod())) {
                        exchange.getResponseHeaders().set("Allow","GET");
                        exchange.sendResponseHeaders(405,-1);
                        return;
                    }
                    byte[] body;
                    try { body=scrape.get().getBytes(StandardCharsets.UTF_8); }
                    catch(RuntimeException failure) {
                        exchange.sendResponseHeaders(503,-1);
                        return;
                    }
                    exchange.getResponseHeaders().set("Content-Type","text/plain; version=0.0.4; charset=utf-8");
                    exchange.getResponseHeaders().set("Cache-Control","no-store");
                    exchange.sendResponseHeaders(200,body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
            return new MetricsEndpoint(server);
        } catch(RuntimeException | Error failure) {
            server.stop(0);
            throw failure;
        }
    }

    int port() { return server.getAddress().getPort(); }
    @Override public synchronized void close() {
        if(!closed) { closed=true; server.stop(0); }
    }
}
