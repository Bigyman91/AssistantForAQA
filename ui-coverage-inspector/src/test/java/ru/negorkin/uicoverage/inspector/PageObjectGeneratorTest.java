package ru.negorkin.uicoverage.inspector;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.inspector.codegen.PageObjectGenerator;
import ru.negorkin.uicoverage.inspector.codegen.PageObjectGenerator.GeneratedFile;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;
import ru.negorkin.uicoverage.selenide.engine.Locator;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Generator logic without a browser: locator choice, collections, fragments, escaping. */
public class PageObjectGeneratorTest {

    private static final ContainerInfo DIALOG =
            new ContainerInfo("modal", "Удалить заказ?", null, "//div[@role='dialog'][.//h2[normalize-space()='Удалить заказ?']]", false);

    private static Locator ok(String value, String strategy)      { return new Locator(value, strategy, false, false); }
    private static Locator fragile(String value, String strategy) { return new Locator(value, strategy, true, false); }

    private static InspectedElement el(String tag, String text, Locator css, Locator xpath, ContainerInfo container) {
        Map<String, String> attrs = new HashMap<>();
        attrs.put("tag", tag);
        attrs.put("text", text);
        return new InspectedElement(attrs, container, css, xpath, List.of(), true, InspectedElement.SCAN, List.of());
    }

    private static List<GeneratedFile> generate(InspectedElement... elements) {
        return generate(LocatorStyle.AUTO, elements);
    }

    private static List<GeneratedFile> generate(LocatorStyle style, InspectedElement... elements) {
        PageInspection page = new PageInspection(new PageKey("/orders/{id}"));
        page.addUrl("https://app/orders/42");
        for (InspectedElement e : elements) page.add(e);
        return new PageObjectGenerator("my.pages", style).generate(page);
    }

    private static InspectedElement[] mixed() {
        return new InspectedElement[]{
                el("button", "Сохранить", ok("[data-testid=\"save\"]", "testid"), ok("//button[@data-testid='save']", "testid"), null),
                el("button", "Отмена", ok("button.secondary", "class"), ok("//button[normalize-space()='Отмена']", "text"), null),
                el("a", "Справка", fragile("body > div > a", "path"), ok("//a[normalize-space()='Справка']", "text"), null),
                el("button", "Открыть", fragile("tr:nth-of-type(1) > td > button", "path"), fragile("(//button[normalize-space()='Открыть'])[1]", "text"), null),
                el("button", "Открыть", fragile("tr:nth-of-type(2) > td > button", "path"), fragile("(//button[normalize-space()='Открыть'])[2]", "text"), null),
                el("span", "Без css", null, ok("//span[normalize-space()='Без css']", "text"), null)
        };
    }

    @Test
    public void cssStyleUsesOnlyCss() {
        String src = generate(LocatorStyle.CSS, mixed()).get(0).source();
        assertThat(src)
                .contains("sokhranitButton = $(\"[data-testid=\\\"save\\\"]\");")
                .contains("otmenaButton = $(\"button.secondary\");")
                .contains("spravkaLink = $(\"body > div > a\");")
                .contains("// TODO: fragile locator — ask developers for a data-testid (stable XPath: //a[normalize-space()='Справка'])")
                .contains("public final ElementsCollection otkrytButtons = $$(\"tr > td > button\");")
                // no CSS locator at all → XPath is the only option
                .contains("$x(\"//span[normalize-space()='Без css']\")")
                .doesNotContain("$$x(")
                .contains("import static com.codeborne.selenide.Selenide.$$;");
    }

    @Test
    public void xpathStyleUsesOnlyXpath() {
        String src = generate(LocatorStyle.XPATH, mixed()).get(0).source();
        assertThat(src)
                .contains("sokhranitButton = $x(\"//button[@data-testid='save']\");")
                .contains("otmenaButton = $x(\"//button[normalize-space()='Отмена']\");")
                .contains("spravkaLink = $x(\"//a[normalize-space()='Справка']\");")
                .contains("public final ElementsCollection otkrytButtons = $$x(\"//button[normalize-space()='Открыть']\");")
                .doesNotContain(" = $(\"")
                .doesNotContain("$$(")
                .doesNotContain("import static com.codeborne.selenide.Selenide.$;");
    }

    @Test
    public void xpathStyleKeepsShadowCss() {
        InspectedElement shadow = new InspectedElement(Map.of("tag", "button", "text", "Оценить"), null,
                ok("button", "tag"), null, List.of("#rating"), true, InspectedElement.SCAN, List.of());
        assertThat(generate(LocatorStyle.XPATH, shadow).get(0).source())
                .contains("otsenitButton = $(shadowCss(\"button\", \"#rating\"));");
    }

    @Test
    public void prefersCssButTextXpathOverStructuralCss() {
        String src = generate(
                el("button", "Сохранить", ok("[data-testid=\"save\"]", "testid"), ok("//button[@data-testid='save']", "testid"), null),
                el("button", "Отмена", ok("button.secondary", "class"), ok("//button[normalize-space()='Отмена']", "text"), null)
        ).get(0).source();

        assertThat(src)
                .contains("package my.pages;")
                .contains("@Page(url = \"/orders/{id}\")")
                .contains("public class OrdersPage {")
                .contains("public final SelenideElement sokhranitButton = $(\"[data-testid=\\\"save\\\"]\");")
                .contains("public final SelenideElement otmenaButton = $x(\"//button[normalize-space()='Отмена']\");")
                .contains("import static com.codeborne.selenide.Selenide.$;")
                .contains("import static com.codeborne.selenide.Selenide.$x;");
    }

    @Test
    public void indexOnlyElementsBecomeOneCollection() {
        String src = generate(
                el("button", "Открыть", fragile("tr:nth-of-type(1) > td > button", "path"), fragile("(//button[normalize-space()='Открыть'])[1]", "text"), null),
                el("button", "Открыть", fragile("tr:nth-of-type(2) > td > button", "path"), fragile("(//button[normalize-space()='Открыть'])[2]", "text"), null)
        ).get(0).source();

        assertThat(src).contains("public final ElementsCollection otkrytButtons = $$x(\"//button[normalize-space()='Открыть']\");")
                       .contains("// 2 similar elements")
                       .doesNotContain("TODO");
    }

    @Test
    public void singleFragileLocatorGetsTodo() {
        String src = generate(
                el("button", "", fragile("body > div > button", "path"), fragile("/html[1]/body[1]/div[1]/button[1]", "path"), null)
        ).get(0).source();
        assertThat(src).contains("// TODO: fragile locator").contains("public final SelenideElement button = ");
    }

    @Test
    public void modalsBecomeFragments() {
        List<GeneratedFile> files = generate(
                el("button", "Создать", ok("#create", "id"), ok("//button[@id='create']", "id"), null),
                el("button", "Удалить", ok("button.danger", "class"),
                        ok("//div[@role='dialog'][.//h2[normalize-space()='Удалить заказ?']]//button[normalize-space()='Удалить']", "text"), DIALOG));

        assertThat(files).extracting(GeneratedFile::className).containsExactly("OrdersPage", "UdalitZakazModal");
        GeneratedFile fragment = files.get(1);
        assertThat(fragment.relativePath()).isEqualTo("my/pages/UdalitZakazModal.java");
        assertThat(fragment.source())
                .contains("@Fragment(of = \"Удалить заказ?\")")
                .contains("import ru.negorkin.uicoverage.selenide.annotation.Fragment;")
                .doesNotContain("#create");
        assertThat(files.get(0).source()).doesNotContain("Удалить");
    }

    @Test
    public void duplicateNamesAreNumberedAndQuotesEscaped() {
        String src = generate(
                el("button", "Say \"hi\"", ok("#a", "id"), ok("//button[@id='a']", "id"), null),
                el("button", "Say \"hi\"", ok("#b", "id"), ok("//button[@id='b']", "id"), null)
        ).get(0).source();
        assertThat(src).contains("sayHiButton = $(\"#a\")").contains("sayHiButton2 = $(\"#b\")")
                       .contains("@UiElement(name = \"Say \\\"hi\\\"\")");
    }

    @Test
    public void shadowElementsUseShadowCss() {
        InspectedElement shadow = new InspectedElement(Map.of("tag", "button", "text", "Оценить"), null,
                ok("button", "tag"), null, List.of("#rating"), true, InspectedElement.SCAN, List.of());
        String src = generate(shadow).get(0).source();
        assertThat(src).contains("otsenitButton = $(shadowCss(\"button\", \"#rating\"));")
                       .contains("import static com.codeborne.selenide.Selectors.shadowCss;");
    }

    @Test
    public void classNameHintWins() {
        PageInspection page = new PageInspection(new PageKey("/x"));
        page.classNameHint("CheckoutPage");
        page.add(el("button", "Pay", ok("#pay", "id"), ok("//button[@id='pay']", "id"), null));
        assertThat(new PageObjectGenerator("p").generate(page).get(0).className()).isEqualTo("CheckoutPage");
    }
}
