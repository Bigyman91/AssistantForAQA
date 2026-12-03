package ru.negorkin.uicoverage.inspector;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.WebDriverRunner;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.pageobject.JavaParserPageObjectScanner;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Page → engine structure → generated PageObject → PageObject scanner: blocks, records by id / link and
 * data-testid candidates come out as code the coverage understands.
 */
public class StructuredGenerationTest {

    private LocalSite site;
    private String source;
    private Map<String, CoverageEntry> scanned;
    private List<CoverageEntry> entries;

    @BeforeClass
    public void generateAndScan() throws IOException {
        site = LocalSite.start();
        Configuration.browser = "chrome";
        Configuration.headless = true;

        UiInspector inspector = UiInspector.standalone();
        Selenide.open(site.baseUrl() + "/records.html");
        inspector.capture(WebDriverRunner.getWebDriver());

        Path out = Path.of("target", "structured-generation");
        if (Files.exists(out)) {
            try (Stream<Path> s = Files.walk(out)) {
                for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        inspector.write(out, "gen.pages", LocatorStyle.XPATH);
        Path sources = out.resolve("pageobjects");
        source = Files.readString(sources.resolve("gen/pages/RecordsPage.java"));

        CoverageInventory inventory = new CoverageInventory();
        new JavaParserPageObjectScanner(List.of(sources), List.of("gen.pages"), true, 5, Map.of(),
                new UrlNormalizer("", List.of(), List.of()), inventory).scan();
        entries = inventory.entriesForPage(new PageKey("/records.html"));
        scanned = entries.stream()
                .collect(Collectors.toMap(CoverageEntry::getDisplayName, Function.identity(), (a, b) -> a));
    }

    @AfterClass(alwaysRun = true)
    public void stop() {
        Selenide.closeWebDriver();
        site.close();
    }

    @Test
    public void recordsByIdAttributeBecomeMethodsTakingTheId() {
        assertThat(source)
                .contains("public final SelenideElement orders = $x(\"//table[contains(@class, 'orders')]\");")
                .contains("public final ElementsCollection orderRows = orders.$$x(\".//tr[@data-row]\");")
                .contains("public SelenideElement orderRow(String id) {\n"
                        + "        return orders.$x(String.format(\".//tr[@data-row='%s']\", id));")
                .contains("return orderRow(id).$x(\".//button[normalize-space()='Открыть']\");")
                .doesNotContain("@data-row='3f2a9c1e", "@data-row='8c1d0b7a");     // no field per record
        assertThat(scanned.get("orders: запись: Открыть").getLocator())
                .isEqualTo("//table[contains(@class, 'orders')] >> .//tr[@data-row] >> .//button[normalize-space()='Открыть']");
    }

    @Test
    public void recordsWithoutIdUseTheUniqueLinkSegment() {
        assertThat(source)
                .contains("return articles.$x(String.format(\".//li[.//a[@href='/article/%s']]\", id));")
                .contains("return articleRow(id).$x(\".//button[normalize-space()='Like']\");");
        assertThat(scanned.get("articles: запись: Like").getLocator())
                .contains(".//li[.//a[starts-with(@href, '/article/')]]");
    }

    @Test
    public void elementsWithoutAnyAnchorAreDataTestIdCandidates() {
        assertThat(source)
                .contains("@UiElement(name = \"Экспорт\", suggestedTestId = \"eksport-button\")")
                .contains("@UiElement(name = \"Экспорт\", suggestedTestId = \"eksport-button-2\")")
                .contains("TODO: нужен data-testid=\"eksport-button\"");
        assertThat(entries).filteredOn(e -> e.getSuggestedTestId() != null)
                .extracting(CoverageEntry::getSuggestedTestId).containsExactlyInAnyOrder("eksport-button", "eksport-button-2");
    }

    @Test
    public void sameElementInTwoBlocksIsDeclaredFromItsBlock() {
        assertThat(source)
                .contains("public final SelenideElement filters = $x(\"//div[contains(@class, 'filters')]\");")
                .contains("filters.$x(\".//button[normalize-space()='Сбросить']\")")
                .contains("public final SelenideElement toolbar = $x(\"//div[contains(@class, 'toolbar')]\");")
                .contains("toolbar.$x(\".//button[normalize-space()='Сбросить']\")");
        assertThat(scanned.get("filters: Сбросить").getLocator())
                .isEqualTo("//div[contains(@class, 'filters')] >> .//button[normalize-space()='Сбросить']");
    }

    @Test
    public void numberedItemsWithoutIdsTakeTheNumber() {
        assertThat(source)
                .contains("public SelenideElement paginationItem(String number) {\n"
                        + "        return pagination.$x(String.format(\".//li[normalize-space()='%s']\", number));")
                .contains("return paginationItem(number).$x(")
                .doesNotContain("button[normalize-space()='2']");
        assertThat(scanned.values()).filteredOn(e -> e.getLocator() != null && e.getLocator().contains("pagination"))
                .extracting(CoverageEntry::getLocator)
                .anySatisfy(l -> assertThat(l).contains(".//li[string-length(normalize-space()) > 0]"));
    }

    @Test
    public void uniqueElementsStayPlainFields() {
        assertThat(source).contains("produktInput = $x(\"//input[@name='product']\")")
                .contains("naytiButton = $x(\"//button[normalize-space()='Найти']\")");
    }
}
