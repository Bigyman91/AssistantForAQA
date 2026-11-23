package ru.negorkin.uicoverage.example;

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Selenide;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.report.ElementCoverage;
import ru.negorkin.uicoverage.example.pages.CatalogPage;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.codeborne.selenide.Selenide.$;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * PageObject ↔ DOM matching on selectors beyond {@code #id} / {@code data-testid}.
 * Before matching moved into the browser, every element here was both UNCOVERED_DECLARED and GHOST.
 */
public class CatalogCoverageTest {

    private static final PageKey CATALOG = new PageKey("/catalog.html");

    @BeforeClass(alwaysRun = true)
    public void setUp() throws Exception {
        ExampleEnvironment.start();
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
    }

    @Test
    public void everySelectorStyleIsMatched() {
        Selenide.open("/catalog.html");
        CatalogPage page = new CatalogPage();

        page.searchInput.setValue("чай");                 // [name=query]
        page.searchButton.click();                        // class chain
        page.inStock.click();                             // Selenide chain
        page.sortSelect.selectOption("Название");         // tag#id, implemented in JS by Selenide
        page.secondBuy.click();                           // $$().get(1) — also a member of buyButtons
        page.loadMore.shouldBe(Condition.visible);        // XPath
        page.helpLink.shouldHave(Condition.text("Помощь")); // byText
        $(".ghost-btn").click();                          // not in any PageObject

        Map<String, CoverageEntry> byName = ExampleEnvironment.bean(CoverageInventory.class)
                .entriesForPage(CATALOG).stream()
                .filter(CoverageEntry::isInPageObject)
                .collect(Collectors.toMap(CoverageEntry::getDisplayName, Function.identity()));

        System.out.println("=== INVENTORY /catalog.html ===");
        ExampleEnvironment.bean(CoverageInventory.class).entriesForPage(CATALOG).forEach(e ->
                System.out.printf("  %-22s %-16s %-11s %s%n", e.getDisplayName(), state(e),
                        e.getMaxInteraction(), e.getOrigins()));

        assertThat(byName).hasSize(11);

        assertThat(byName).allSatisfy((name, e) ->
                assertThat(e.isInDom()).as("%s seen in DOM", name).isEqualTo(!name.equals("Promo close")));

        assertInteraction(byName, "Search input",      InteractionType.INTERACTED);
        assertInteraction(byName, "Search button",     InteractionType.INTERACTED);
        assertInteraction(byName, "In stock checkbox", InteractionType.INTERACTED);
        assertInteraction(byName, "Sort select",       InteractionType.INTERACTED);
        assertInteraction(byName, "Second buy button", InteractionType.INTERACTED);
        assertInteraction(byName, "Buy buttons",       InteractionType.INTERACTED);
        assertInteraction(byName, "Load more",         InteractionType.VERIFIED);
        assertInteraction(byName, "Help link",         InteractionType.VERIFIED);

        assertThat(state(byName.get("Filters panel"))).isEqualTo("UNCOVERED_DECLARED");
        assertThat(state(byName.get("Products"))).isEqualTo("UNCOVERED_DECLARED");
        assertThat(state(byName.get("Promo close"))).isEqualTo("NEVER_IN_DOM");
        assertThat(byName.get("Buy buttons").isCollection()).isTrue();
        assertThat(byName.get("In stock checkbox").getLocator()).isEqualTo("[data-qa=filters] >> input[type=checkbox]");

        List<CoverageEntry> ghosts = ExampleEnvironment.bean(CoverageInventory.class)
                .entriesForPage(CATALOG).stream().filter(CoverageEntry::isGhost).toList();
        assertThat(ghosts).as("only the undeclared button is a ghost").singleElement()
                .satisfies(g -> {
                    assertThat(g.getDisplayName()).contains("Неучтённая кнопка");
                    // ready-to-paste selectors for the PageObject
                    assertThat(g.getSuggestedCss()).isEqualTo("button.ghost-btn");
                    assertThat(g.getSuggestedXpath()).isEqualTo("//button[normalize-space()='Неучтённая кнопка']");
                });

        // visual report: page screenshot, element boxes, collection "touched N of M"
        CoverageInventory inventory = ExampleEnvironment.bean(CoverageInventory.class);
        var shot = inventory.screenshot(CATALOG).orElseThrow();
        assertThat(shot.fullPage()).isTrue();
        assertThat(java.nio.file.Path.of("target/ui-coverage/screenshots", shot.file())).isRegularFile();
        assertThat(byName.get("Search button").getRect()).isNotNull();
        assertThat(byName.get("Promo close").getRect()).as("never rendered: no box").isNull();
        assertThat(byName.get("Buy buttons").getCollectionSize()).isEqualTo(3);
        assertThat(byName.get("Buy buttons").getTouchedItems()).isEqualTo(1);
        assertThat(byName.get("Products").getTouchedItems()).isZero();

        // PageObject quality hints for this page
        var hints = ru.negorkin.uicoverage.core.report.QualityAnalyzer.analyze(inventory, inventory.allEntries()).stream()
                .filter(h -> h.page().equals("/catalog.html")).toList();
        assertThat(hints).filteredOn(h -> h.kind() == ru.negorkin.uicoverage.core.report.QualityHint.Kind.FRAGILE_LOCATOR)
                .extracting(h -> h.element()).containsExactly("Second buy button");      // $$(...).get(1)
        assertThat(hints).filteredOn(h -> h.kind() == ru.negorkin.uicoverage.core.report.QualityHint.Kind.DEAD_FIELD)
                .extracting(h -> h.element()).containsExactly("Promo close");
        assertThat(hints).filteredOn(h -> h.kind() == ru.negorkin.uicoverage.core.report.QualityHint.Kind.GHOST_CANDIDATE)
                .singleElement().satisfies(h -> assertThat(h.locator()).isEqualTo("button.ghost-btn"));

        // element ↔ test relation and where the field is declared
        CoverageEntry search = byName.get("Search button");
        assertThat(search.getTests()).containsOnlyKeys(getClass().getName() + "#everySelectorStyleIsMatched");
        assertThat(search.getDeclaredAt()).matches("src/test/java/ru/negorkin/uicoverage/example/pages/CatalogPage\\.java:\\d+");
    }

    private static void assertInteraction(Map<String, CoverageEntry> byName, String name, InteractionType expected) {
        CoverageEntry e = byName.get(name);
        assertThat(e).as(name).isNotNull();
        assertThat(e.getMaxInteraction()).as("%s max interaction", name).isEqualTo(expected);
    }

    private static String state(CoverageEntry e) {
        return new ElementCoverage(e).getState();
    }
}
