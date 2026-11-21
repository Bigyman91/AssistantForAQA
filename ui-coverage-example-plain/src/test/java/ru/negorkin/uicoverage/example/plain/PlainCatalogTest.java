package ru.negorkin.uicoverage.example.plain;

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.example.plain.pages.CatalogPage;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.codeborne.selenide.Selenide.$;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * No Spring, no listener declaration: {@code ui-coverage-testng} registers itself via ServiceLoader,
 * the configuration comes from {@code src/test/resources/ui-coverage.yml}.
 */
public class PlainCatalogTest {

    private LocalSite site;

    @BeforeClass
    public void setUp() {
        site = LocalSite.start();
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.baseUrl = site.baseUrl();
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
        site.close();
    }

    @Test
    public void coverageWorksWithoutSpring() {
        Selenide.open("/catalog.html");
        CatalogPage page = new CatalogPage();
        page.searchInput.setValue("чай");
        page.searchButton.click();
        page.inStock.click();
        page.sortSelect.selectOption("Название");
        page.secondBuy.click();
        page.loadMore.shouldBe(Condition.visible);
        page.helpLink.shouldHave(Condition.text("Помощь"));
        $(".ghost-btn").click();

        UiCoverage coverage = UiCoverage.current().orElseThrow();
        assertThat(coverage.config().pageObjects.basePackages)
                .as("loaded from ui-coverage.yml").containsExactly("ru.negorkin.uicoverage.example.plain.pages");

        Map<String, CoverageEntry> byName = coverage.inventory().entriesForPage(new PageKey("/catalog.html")).stream()
                .collect(Collectors.toMap(CoverageEntry::getDisplayName, Function.identity(), (a, b) -> a));
        assertThat(byName.get("Search button").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(byName.get("Sort select").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(byName.get("Load more").getMaxInteraction()).isEqualTo(InteractionType.VERIFIED);
        assertThat(byName.get("Неучтённая кнопка").isGhost()).isTrue();
    }
}
