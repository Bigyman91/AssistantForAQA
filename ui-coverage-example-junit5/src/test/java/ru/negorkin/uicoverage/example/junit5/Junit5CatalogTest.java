package ru.negorkin.uicoverage.example.junit5;

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.example.junit5.pages.CatalogPage;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.codeborne.selenide.Selenide.$;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * JUnit 5 without Spring and without {@code @ExtendWith}: the extension is auto-detected
 * ({@code junit-platform.properties}), configuration comes from {@code ui-coverage.properties}.
 */
class Junit5CatalogTest {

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
    void coverageWorksWithJunit5() {
        Selenide.open("/catalog.html");
        CatalogPage page = new CatalogPage();
        page.searchInput.setValue("чай");
        page.searchButton.click();
        page.helpLink.shouldHave(Condition.text("Помощь"));
        $(".ghost-btn").click();

        UiCoverage coverage = UiCoverage.current().orElseThrow();
        assertThat(coverage.config().knownPages).as("loaded from ui-coverage.properties").containsExactly("/catalog.html");

        Map<String, CoverageEntry> byName = coverage.inventory().entriesForPage(new PageKey("/catalog.html")).stream()
                .collect(Collectors.toMap(CoverageEntry::getDisplayName, Function.identity(), (a, b) -> a));
        assertThat(byName.get("Search input").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(byName.get("Search button").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(byName.get("Help link").getMaxInteraction()).isEqualTo(InteractionType.VERIFIED);
        assertThat(byName.get("Неучтённая кнопка").isGhost()).isTrue();
        assertThat(byName.get("Filters panel").isUncoveredDeclared()).isTrue();
    }
}
