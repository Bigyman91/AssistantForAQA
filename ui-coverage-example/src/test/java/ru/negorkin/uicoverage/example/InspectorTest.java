package ru.negorkin.uicoverage.example;

import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.WebDriver;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.model.PageObjectElement;
import ru.negorkin.uicoverage.core.model.PoLocator;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.inspector.InspectedElement;
import ru.negorkin.uicoverage.inspector.InspectorWebDriverListener;
import ru.negorkin.uicoverage.inspector.PageInspection;
import ru.negorkin.uicoverage.inspector.UiInspector;
import ru.negorkin.uicoverage.selenide.dom.DomInventoryScanner;
import ru.negorkin.uicoverage.selenide.engine.ElementInfo;
import ru.negorkin.uicoverage.selenide.engine.LocatorMatch;
import ru.negorkin.uicoverage.selenide.engine.ScanOptions;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;
import ru.negorkin.uicoverage.selenide.pageobject.JavaParserPageObjectScanner;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$x;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Inspector end to end on {@code orders.html}: passive collection during a test (incl. a portal modal
 * that is opened and closed), PageObject generation, compilation, and a coverage check proving the
 * generated PageObjects locate every element — no false GHOSTs.
 */
public class InspectorTest {

    private static final Path OUT = Path.of("target", "inspector-test");
    private static final String PACKAGE = "generated.pages";

    private final SelectorEngine engine = new SelectorEngine();
    private UiInspector inspector;
    private InspectorWebDriverListener passive;

    @BeforeClass(alwaysRun = true)
    public void setUp() throws Exception {
        ExampleEnvironment.start();
        inspector = new UiInspector(engine, ExampleEnvironment.bean(UrlNormalizer.class),
                ExampleEnvironment.bean(PageObjectRegistry.class), null, List.of());
        passive = new InspectorWebDriverListener(inspector);
        WebDriverRunner.addListener(passive);   // applies to the driver created by the next open()
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
        WebDriverRunner.removeListener(passive);
    }

    private static WebDriver driver() {
        return WebDriverRunner.getWebDriver();
    }

    // ── collection ────────────────────────────────────────────────────────────

    @Test
    public void collectsPageHiddenModalPortalAndShadowDom() throws IOException {
        Selenide.open("/orders.html");
        $("#open-filters").click();                                       // portal appears
        $("[placeholder='Номер заказа']").setValue("42");
        $x("//button[normalize-space()='Применить']").click();            // portal removed
        $("[data-testid=create-order]").click();                          // one more action → drain

        PageInspection page = inspector.page("/orders.html").orElseThrow();
        Map<String, InspectedElement> byLabel = new LinkedHashMap<>();
        page.elements().forEach(e -> byLabel.putIfAbsent(e.label(), e));

        // label-only input (generated id)
        assertThat(byLabel.get("Телефон").xpath().value())
                .isEqualTo("//label[normalize-space()='Телефон']/following::input[1]");
        // hidden modal kept in DOM
        assertThat(byLabel.get("Отмена").inModal()).isTrue();
        assertThat(byLabel.get("Отмена").visible()).isFalse();
        // portal: recorded while it existed, gone by now
        InspectedElement apply = byLabel.get("Применить");
        assertThat(apply).isNotNull();
        assertThat(apply.source()).isEqualTo(InspectedElement.OBSERVED);
        assertThat(apply.container().title()).isEqualTo("Фильтры");
        assertThat($x("//button[normalize-space()='Применить']").exists()).isFalse();
        // shadow DOM
        assertThat(byLabel.get("Оценить").shadowHosts()).containsExactly("#rating");

        inspector.write(OUT, PACKAGE);
        assertThat(OUT.resolve("elements.json")).exists();
        assertThat(OUT.resolve("elements.md")).content().contains("Модалка «Фильтры»", "Модалка «Удалить заказ?»");
    }

    // ── generation ────────────────────────────────────────────────────────────

    @Test(dependsOnMethods = "collectsPageHiddenModalPortalAndShadowDom")
    public void generatedPageObjectsCompile() throws IOException {
        Path src = OUT.resolve("pageobjects");
        Path pkg = src.resolve(PACKAGE.replace('.', '/'));
        assertThat(pkg.resolve("OrdersPage.java")).exists();
        assertThat(pkg.resolve("FiltryModal.java")).exists();
        assertThat(pkg.resolve("UdalitZakazModal.java")).exists();

        String orders = Files.readString(pkg.resolve("OrdersPage.java"));
        System.out.println("=== OrdersPage.java ===\n" + orders);
        assertThat(orders)
                .contains("@Page(url = \"/orders.html\")")
                .contains("$(\"[data-testid=\\\"create-order\\\"]\")")
                .contains("$x(\"//label[normalize-space()='Телефон']/following::input[1]\")")
                .contains("ElementsCollection otkrytButtons = $$x(\"//button[normalize-space()='Открыть']\")")
                .contains("$(shadowCss(\"button\", \"#rating\"))");
        assertThat(Files.readString(pkg.resolve("FiltryModal.java")))
                .contains("@Fragment(of = \"Фильтры\")")
                .contains("statusSelect = $(\"select[name=\\\"status\\\"]\")");   // not named after option texts

        List<String> files;
        try (Stream<Path> s = Files.walk(src)) {
            files = s.filter(p -> p.toString().endsWith(".java")).map(Path::toString).toList();
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        Path classes = Files.createDirectories(OUT.resolve("classes"));
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        List<String> args = new ArrayList<>(List.of("-d", classes.toString(),
                "-cp", System.getProperty("java.class.path"), "-encoding", "UTF-8"));
        args.addAll(files);
        int rc = javac.run(null, null, err, args.toArray(String[]::new));
        assertThat(rc).as("javac:\n%s", err).isZero();
    }

    /** Every generated locator finds its element; every interactive element is declared → no GHOSTs. */
    @Test(dependsOnMethods = "generatedPageObjectsCompile")
    public void generatedPageObjectsGiveCleanCoverage() {
        UrlNormalizer normalizer = ExampleEnvironment.bean(UrlNormalizer.class);
        CoverageInventory inventory = new CoverageInventory();
        PageObjectRegistry registry = new PageObjectRegistry();
        int fields = new JavaParserPageObjectScanner(List.of(OUT.resolve("pageobjects")), List.of(), true, 5,
                Map.of(), normalizer, inventory, registry).scan();
        assertThat(fields).isGreaterThan(10);

        Selenide.open("/orders.html");
        $("#open-filters").click();   // portal open: its fragment must be locatable too

        Map<String, PoLocator> locators = new LinkedHashMap<>();
        Map<String, String> names = new HashMap<>();
        for (PageObjectElement f : registry.all()) {
            if (!f.isResolvable()) continue;   // shadowCss fields: not evaluated by the coverage engine
            locators.put(f.declaredIn(), f.locator());
            names.put(f.declaredIn(), f.locator().display());
        }
        Map<String, LocatorMatch> matches = engine.matchLocators(driver(), locators);
        assertThat(matches).allSatisfy((field, m) ->
                assertThat(m.count()).as("%s → %s", field, names.get(field)).isPositive());

        List<ElementInfo> undeclared = engine.scan(driver(), ScanOptions.coverage(null, List.of()).withLocators(locators))
                .elements().stream().filter(e -> e.locatorIds().isEmpty()).toList();
        assertThat(undeclared).as("interactive elements not covered by generated PageObjects")
                .extracting(e -> e.attributes().get("cssPath")).isEmpty();

        // fragments land on the global page key and are seen by the DOM scan
        DomInventoryScanner scanner = new DomInventoryScanner(inventory, new ElementKeyResolver(true),
                null, List.of(), engine, registry);
        scanner.scan(driver(), normalizer.normalizeLiveUrl(driver().getCurrentUrl()));
        assertThat(inventory.entriesForPage(PageKey.GLOBAL)).filteredOn(CoverageEntry::isInDom)
                .extracting(CoverageEntry::getDisplayName).contains("Применить");
        assertThat(inventory.allEntries()).noneMatch(CoverageEntry::isGhost);
    }

    @Test
    public void dumpOneLiner() throws IOException {
        Selenide.open("/orders.html");
        Path out = UiInspector.dump("orders draft");
        assertThat(out).isEqualTo(Path.of("target", "ui-inspector", "ordersDraft"));
        assertThat(out.resolve("pageobjects/generated/pages/OrdersDraftPage.java")).content()
                .contains("public class OrdersDraftPage");
        assertThat(out.resolve("elements.md")).exists();
    }

    // ── comparison with existing PageObjects ─────────────────────────────────

    @Test
    public void comparesWithExistingPageObject() {
        Selenide.open("/catalog.html");
        PageInspection catalog = inspector.page("/catalog.html").orElseThrow();

        assertThat(catalog.hasPageObjects()).isTrue();
        assertThat(catalog.undeclaredElements()).extracting(InspectedElement::label)
                .contains("Неучтённая кнопка")
                .doesNotContain("Найти", "Показать ещё", "Помощь");
        assertThat(catalog.missingFields()).isEmpty();
        assertThat(catalog.elements()).filteredOn(e -> e.label().equals("Найти")).singleElement()
                .satisfies(e -> assertThat(e.coveredBy()).containsExactly("CatalogPage#searchButton"));
    }
}
