package ru.negorkin.uicoverage.example.plain;

import com.codeborne.selenide.CollectionCondition;
import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.WebDriverRunner;
import com.codeborne.selenide.logevents.SelenideLogger;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.example.plain.pages.CatalogPage;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.listener.SelenideCoverageListener;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.codeborne.selenide.Selenide.$;

/**
 * Overhead of coverage tracking on a typical Selenide scenario. Manual, not part of the build:
 * <pre>./mvnw -pl ui-coverage-example-plain test -Dtest=OverheadBenchmark -Dsurefire.failIfNoSpecifiedTests=false</pre>
 * Rounds alternate (without / with tracking) on fresh drivers; medians are compared.
 */
public class OverheadBenchmark {

    private static final int ROUNDS = 5;
    private static final int ITERATIONS = 5;

    private LocalSite site;

    @BeforeClass(groups = "benchmark")
    public void setUp() {
        site = LocalSite.start();
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.baseUrl = site.baseUrl();
    }

    @AfterClass(groups = "benchmark", alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
        if (site != null) site.close();
    }

    @Test(groups = "benchmark")
    public void overhead() {
        UiCoverage coverage = UiCoverage.current()
                .orElseThrow(() -> new org.testng.SkipException("coverage disabled in this surefire execution"));
        List<Long> without = new ArrayList<>(), with = new ArrayList<>();

        tracking(coverage, false); scenario();   // warm-up both modes
        tracking(coverage, true);  scenario();

        for (int r = 0; r < ROUNDS; r++) {
            tracking(coverage, false); without.add(timed());
            tracking(coverage, true);  with.add(timed());
        }
        long base = median(without), tracked = median(with);
        System.out.printf("%n=== OVERHEAD (%d x %d iterations) ===%nwithout tracking: %d ms (median of %s)%n"
                        + "with tracking:    %d ms (median of %s)%noverhead:         %.1f%%%n%n",
                ROUNDS, ITERATIONS, base, without, tracked, with, (tracked - base) * 100.0 / base);
    }

    private static void tracking(UiCoverage coverage, boolean on) {
        Selenide.closeWebDriver();   // listeners apply to drivers created afterwards
        if (on) {
            WebDriverRunner.addListener(coverage.webDriverListener());
            SelenideCoverageListener.register();
        } else {
            WebDriverRunner.removeListener(coverage.webDriverListener());
            SelenideLogger.removeListener(SelenideCoverageListener.NAME);
        }
    }

    private static long timed() {
        long start = System.nanoTime();
        for (int i = 0; i < ITERATIONS; i++) scenario();
        return (System.nanoTime() - start) / 1_000_000;
    }

    /** Navigation + typical actions and checks. */
    private static void scenario() {
        Selenide.open("/catalog.html");
        CatalogPage page = new CatalogPage();
        page.searchInput.setValue("чай");
        page.searchInput.shouldHave(Condition.value("чай"));
        page.searchButton.click();
        page.inStock.click();
        page.inStock.shouldBe(Condition.checked);
        page.sortSelect.selectOption("Название");
        page.buyButtons.shouldHave(CollectionCondition.size(3));
        page.secondBuy.click();
        page.loadMore.shouldBe(Condition.visible).shouldHave(Condition.text("Показать ещё"));
        page.helpLink.shouldHave(Condition.text("Помощь"));
        $(".ghost-btn").click();
    }

    private static long median(List<Long> values) {
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }
}
