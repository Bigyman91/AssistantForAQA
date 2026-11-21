package ru.negorkin.uicoverage.example;

import com.codeborne.selenide.Configuration;
import com.sun.net.httpserver.HttpServer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;

/**
 * Shared, start-once environment for the example tests:
 * a local HTTP server for the demo pages and the Spring context with the coverage beans.
 *
 * <p>The context is intentionally never closed by tests — the TestNG coverage listener
 * needs it in {@code onFinish} to write the report.</p>
 */
final class ExampleEnvironment {

    static final String[] PAGES = {"/demo.html", "/catalog.html", "/orders.html"};

    private static ConfigurableApplicationContext context;
    private static String baseUrl;

    private ExampleEnvironment() {}

    static synchronized void start() throws IOException {
        if (context != null) return;

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        for (String page : PAGES) {
            server.createContext(page, exchange -> {
                try (InputStream in = ExampleEnvironment.class.getResourceAsStream(page)) {
                    byte[] body = in != null ? in.readAllBytes() : new byte[0];
                    exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
                    exchange.sendResponseHeaders(in != null ? 200 : 404, body.length);
                    try (OutputStream out = exchange.getResponseBody()) { out.write(body); }
                }
            });
        }
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0)));
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        // Selenide config — must be set before the first driver is created.
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.timeout = 4000;
        Configuration.browserSize = "1280x800";
        Configuration.baseUrl = baseUrl;

        // Spring: coverage beans + PageObject scan, before the first test interacts with the browser.
        context = new SpringApplication(ExampleApp.class).run("--ui-coverage.base-url=" + baseUrl);
    }

    static <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    /** Minimal Spring Boot app to bootstrap the coverage autoconfiguration. */
    @SpringBootApplication
    static class ExampleApp {}
}
