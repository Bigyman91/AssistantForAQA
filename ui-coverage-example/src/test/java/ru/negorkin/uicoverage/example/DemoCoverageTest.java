package ru.negorkin.uicoverage.example;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import com.sun.net.httpserver.HttpServer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.example.pages.DemoPage;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Example integration test that opens a local HTML page over HTTP, interacts with 4 of 10
 * elements and verifies 2 of them. After the run the {@link ru.negorkin.uicoverage.selenide.testng.TestNGCoverageListener}
 * generates the coverage report.
 *
 * <p>The listener is registered via {@code META-INF/services/org.testng.ISuiteListener}
 * and {@code META-INF/services/org.testng.ITestListener} — no {@code @Listeners} needed.</p>
 */
public class DemoCoverageTest {

    private static ConfigurableApplicationContext springContext;
    private static HttpServer httpServer;
    private static String baseUrl;

    @BeforeClass(alwaysRun = true)
    public void setUp() throws Exception {
        // 1. Serve demo.html over HTTP so the page key is "/demo.html", not a file path.
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/demo.html", exchange -> {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream("demo.html")) {
                byte[] body = in != null ? in.readAllBytes() : new byte[0];
                exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) { out.write(body); }
            }
        });
        httpServer.start();
        baseUrl = "http://127.0.0.1:" + httpServer.getAddress().getPort();

        // 2. Selenide config — must be set before the first driver is created.
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.timeout = 4000;
        Configuration.browserSize = "1280x800";
        Configuration.baseUrl = baseUrl;

        // 3. Start Spring so the coverage beans and the PageObject scan are ready
        //    before TestNG fires the first onTestStart.
        springContext = new SpringApplication(DemoApp.class).run(
                "--ui-coverage.base-url=" + baseUrl,
                "--ui-coverage.known-pages=/demo.html");
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
        if (httpServer != null) httpServer.stop(0);
        // Spring context intentionally NOT closed here — TestNGCoverageListener.onFinish
        // needs it to generate the report, and closes it afterwards.
    }

    @Test
    public void coverFourElementsAndVerifyTwo() {
        Selenide.open("/demo.html");

        DemoPage page = new DemoPage();

        // INTERACTED — 4 elements
        page.addressInput.sendKeys("123 Main Street");
        page.phoneInput.sendKeys("+155512345");
        page.applyPromoButton.click();
        page.submitButton.click();

        // VERIFIED — 2 elements read
        page.totalPrice.getText();
        page.deliverySelect.getText();

        CoverageInventory inventory = springContext.getBean(CoverageInventory.class);
        List<CoverageEntry> entries = inventory.allEntries();

        long declared  = entries.stream().filter(CoverageEntry::isInPageObject).count();
        long touched   = entries.stream().filter(CoverageEntry::isTouched).count();
        long untouched = entries.stream().filter(CoverageEntry::isUncoveredDeclared).count();

        System.out.println("=== INVENTORY ===");
        entries.forEach(e -> System.out.println("  " + e.getKey() + " origins=" + e.getOrigins()
                + " touched=" + e.isTouched() + " max=" + e.getMaxInteraction()));
        System.out.println("declared=" + declared + " touched=" + touched + " untouched=" + untouched);

        assertThat(declared).as("PageObject declared elements").isEqualTo(10);
        assertThat(touched).as("touched elements").isGreaterThanOrEqualTo(4);
        assertThat(untouched).as("uncovered declared elements").isLessThanOrEqualTo(6);
    }

    /** Minimal Spring Boot app to bootstrap the coverage autoconfiguration. */
    @SpringBootApplication
    static class DemoApp {}
}
