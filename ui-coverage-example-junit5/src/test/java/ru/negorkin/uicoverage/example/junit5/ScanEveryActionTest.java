package ru.negorkin.uicoverage.example.junit5;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import static com.codeborne.selenide.Selenide.$;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code ui-coverage.scan-on=EVERY_ACTION} (see ui-coverage.properties): content that appears after an
 * action — here a portal modal — is scanned into the inventory without the test touching it.
 */
class ScanEveryActionTest {

    private static LocalSite site;

    @BeforeAll
    static void setUp() {
        site = LocalSite.start();
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.baseUrl = site.baseUrl();
    }

    @AfterAll
    static void tearDown() {
        Selenide.closeWebDriver();
        site.close();
    }

    @Test
    void portalModalIsScannedAfterTheClickThatOpensIt() {
        Selenide.open("/orders.html");
        $("#open-filters").click();

        var orders = UiCoverage.current().orElseThrow().inventory().entriesForPage(new PageKey("/orders.html"));
        assertThat(orders)
                .filteredOn(e -> e.getDisplayName().contains("Применить"))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.isInDom()).isTrue();
                    assertThat(e.isTouched()).as("seen, not touched").isFalse();
                });
        assertThat(orders).extracting(CoverageEntry::getDisplayName).contains("status");
    }
}
