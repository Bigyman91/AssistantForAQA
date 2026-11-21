package ru.negorkin.uicoverage.example;

import com.codeborne.selenide.Configuration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import ru.negorkin.uicoverage.fixtures.LocalSite;

/**
 * Shared, start-once environment for the example tests:
 * the demo pages ({@link LocalSite}) and the Spring context with the coverage beans.
 *
 * <p>The context is intentionally never closed by tests — the coverage report is written when the
 * TestNG suite finishes.</p>
 */
final class ExampleEnvironment {

    private static ConfigurableApplicationContext context;

    private ExampleEnvironment() {}

    static synchronized void start() {
        if (context != null) return;

        LocalSite site = LocalSite.start();
        Runtime.getRuntime().addShutdownHook(new Thread(site::close));

        // Selenide config — must be set before the first driver is created.
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.timeout = 4000;
        Configuration.browserSize = "1280x800";
        Configuration.baseUrl = site.baseUrl();

        // Spring: coverage beans + PageObject scan, before the first test interacts with the browser.
        context = new SpringApplication(ExampleApp.class).run("--ui-coverage.base-url=" + site.baseUrl());
    }

    static <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    /** Minimal Spring Boot app to bootstrap the coverage autoconfiguration. */
    @SpringBootApplication
    static class ExampleApp {}
}
