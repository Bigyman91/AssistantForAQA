package ru.negorkin.uicoverage.inspector;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.inspector.codegen.PageObjectGenerator;
import ru.negorkin.uicoverage.inspector.codegen.PageObjectGenerator.GeneratedFile;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;
import ru.negorkin.uicoverage.selenide.engine.Locator;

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
        PageInspection page = new PageInspection(new PageKey("/orders/{id}"));
        page.addUrl("https://app/orders/42");
        for (InspectedElement e : elements) page.add(e);
        return new PageObjectGenerator("my.pages").generate(page);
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
