package ru.negorkin.uicoverage.fixtures;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;

/**
 * Serves the demo pages ({@code /demo.html}, {@code /catalog.html}, {@code /orders.html}) from the
 * classpath folder {@code site/} on a random local port. Used by the example modules.
 */
public final class LocalSite implements AutoCloseable {

    private final HttpServer server;

    private LocalSite(HttpServer server) {
        this.server = server;
    }

    public static LocalSite start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                try (InputStream in = LocalSite.class.getResourceAsStream("/site" + path)) {
                    byte[] body = in != null && !path.contains("..") ? in.readAllBytes() : new byte[0];
                    exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
                    exchange.sendResponseHeaders(body.length > 0 ? 200 : 404, body.length > 0 ? body.length : -1);
                    if (body.length > 0) {
                        try (OutputStream out = exchange.getResponseBody()) { out.write(body); }
                    }
                } finally {
                    exchange.close();
                }
            });
            server.start();
            return new LocalSite(server);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
