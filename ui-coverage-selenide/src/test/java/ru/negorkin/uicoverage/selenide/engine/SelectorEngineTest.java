package ru.negorkin.uicoverage.selenide.engine;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import ru.negorkin.uicoverage.core.model.PoLocator;
import ru.negorkin.uicoverage.core.model.PoLocator.Step;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Browser tests for {@code selector-engine.js} on {@code engine-fixture.html} (headless Chrome).
 */
public class SelectorEngineTest {

    private final SelectorEngine engine = new SelectorEngine();
    private String fixtureUrl;

    @BeforeClass
    public void startBrowser() {
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.browserSize = "1280x900";
        fixtureUrl = getClass().getResource("/engine-fixture.html").toString();
    }

    @BeforeMethod
    public void openFixture() {
        Selenide.open(fixtureUrl);
    }

    @AfterClass(alwaysRun = true)
    public void stopBrowser() {
        Selenide.closeWebDriver();
    }

    private WebDriver driver() {
        return WebDriverRunner.getWebDriver();
    }

    private SelectorSuggestion suggestFor(By by) {
        return engine.suggest(driver(), driver().findElement(by));
    }

    // ── strategies ────────────────────────────────────────────────────────────

    @Test
    public void testIdWins() {
        SelectorSuggestion s = suggestFor(By.cssSelector("[data-testid=save-order]"));
        assertThat(s.css().value()).isEqualTo("[data-testid=\"save-order\"]");
        assertThat(s.xpath().value()).isEqualTo("//button[@data-testid='save-order']");
        assertThat(s.css().strategy()).isEqualTo("testid");
        assertThat(s.css().fragile()).isFalse();
    }

    @Test
    public void stableId() {
        SelectorSuggestion s = suggestFor(By.id("email"));
        assertThat(s.css().value()).isEqualTo("#email");
        assertThat(s.xpath().value()).isEqualTo("//input[@id='email']");
    }

    @Test
    public void generatedIdIsSkippedInFavourOfLabel() {
        SelectorSuggestion s = suggestFor(By.id(":r1:"));
        assertThat(s.xpath().value()).isEqualTo("//label[normalize-space()='Телефон']/following::input[1]");
        assertThat(s.xpath().strategy()).isEqualTo("label");
        assertThat(s.css().value()).doesNotContain(":r1:");
    }

    @Test
    public void nameAndPlaceholder() {
        assertThat(suggestFor(By.name("city")).css().value()).isEqualTo("input[name=\"city\"]");
        assertThat(suggestFor(By.name("city")).xpath().value()).isEqualTo("//input[@name='city']");
        assertThat(suggestFor(By.cssSelector("[placeholder]")).xpath().value())
                .isEqualTo("//input[@placeholder='Промокод']");
    }

    @Test
    public void nestedTextUsesNormalizeSpace() {
        SelectorSuggestion s = suggestFor(By.cssSelector("div.stat"));
        assertThat(s.xpath().value()).isEqualTo("//div[normalize-space()='12 Pages visited']");
        assertThat(s.css().value()).isEqualTo("div.stat");
    }

    @Test
    public void quotesInTextUseConcat() {
        SelectorSuggestion s = suggestFor(By.xpath("//button[contains(., 'save')]"));
        assertThat(s.xpath().value())
                .isEqualTo("//button[normalize-space()=concat('Don', \"'\", 't \"save\"')]");
    }

    @Test
    public void junkClassIgnoredAriaLabelUsed() {
        SelectorSuggestion s = suggestFor(By.cssSelector("button[aria-label]"));
        assertThat(s.css().value()).isEqualTo("button[aria-label=\"Закрыть\"]");
        assertThat(s.css().value()).doesNotContain("css-1x2y3z");
    }

    @Test
    public void linkGetsTextXpathAndHrefCss() {
        SelectorSuggestion s = suggestFor(By.tagName("a"));
        assertThat(s.xpath().value()).isEqualTo("//a[normalize-space()='Архив']");
        assertThat(s.css().value()).isEqualTo("a[href=\"/orders/archive\"]");
    }

    @Test
    public void submitInputByValue() {
        SelectorSuggestion s = suggestFor(By.cssSelector("input[type=submit]"));
        assertThat(s.css().value()).isEqualTo("input[value=\"Отправить\"]");
        assertThat(s.xpath().value()).isEqualTo("//input[@value='Отправить']");
    }

    @Test
    public void longTextUsesContains() {
        SelectorSuggestion s = suggestFor(By.xpath("//button[starts-with(normalize-space(), 'Подтвердить')]"));
        assertThat(s.xpath().value()).startsWith("//button[contains(normalize-space(), 'Подтвердить согласие");
        assertThat(s.xpath().fragile()).isFalse();
    }

    // ── containers ────────────────────────────────────────────────────────────

    @Test
    public void duplicateTextScopedBySectionAriaLabel() {
        SelectorSuggestion s = suggestFor(By.cssSelector("section button"));
        assertThat(s.xpath().value())
                .isEqualTo("//section[@aria-label='Действия с заказом']//button[normalize-space()='Удалить']");
        assertThat(s.xpath().scoped()).isTrue();
        assertThat(s.css().value()).isEqualTo("section[aria-label=\"Действия с заказом\"] button");
        assertThat(s.css().fragile()).isFalse();
    }

    @Test
    public void duplicateTextScopedByModalHeading() {
        SelectorSuggestion s = suggestFor(By.cssSelector("[role=dialog] button:first-of-type"));
        assertThat(s.xpath().value()).isEqualTo(
                "//div[@role='dialog'][.//h2[normalize-space()='Удалить заказ?']]//button[normalize-space()='Удалить']");
        assertThat(s.xpath().scoped()).isTrue();
        assertThat(s.xpath().fragile()).isFalse();
    }

    @Test
    public void uniqueTextInsideModalNeedsNoScope() {
        SelectorSuggestion s = suggestFor(By.xpath("//button[normalize-space()='Отмена']"));
        assertThat(s.xpath().value()).isEqualTo("//button[normalize-space()='Отмена']");
        assertThat(s.xpath().scoped()).isFalse();
    }

    @Test
    public void indistinguishableRowsFallBackToFragileIndex() {
        SelectorSuggestion s = suggestFor(By.xpath("(//tr)[2]//button"));
        assertThat(s.xpath().value()).isEqualTo("(//button[normalize-space()='Открыть'])[2]");
        assertThat(s.xpath().fragile()).isTrue();
    }

    // ── shadow DOM ────────────────────────────────────────────────────────────

    @Test
    public void shadowDomElementGetsCssAndHostChain() {
        WebElement inner = (WebElement) ((JavascriptExecutor) driver()).executeScript(
                "return document.getElementById('widget').shadowRoot.querySelector('button')");
        SelectorSuggestion s = engine.suggest(driver(), inner);
        assertThat(s.inShadow()).isTrue();
        assertThat(s.shadowHosts()).containsExactly("#widget");
        assertThat(s.css().value()).isEqualTo("button.inner");
        assertThat(s.xpath()).isNull();
    }

    // ── scanning ──────────────────────────────────────────────────────────────

    @Test
    public void coverageScanSkipsHiddenAndShadow() {
        ScanResult r = engine.scan(driver(), ScanOptions.coverage(null, List.of()));
        assertThat(r.elements()).allMatch(ElementInfo::visible);
        assertThat(r.elements()).noneMatch(ElementInfo::inShadow);
        assertThat(r.elements()).noneMatch(e -> e.text().equals("Отмена"));
        assertThat(r.elements()).allMatch(e -> e.selectors() == null);
    }

    @Test
    public void inspectorScanIncludesHiddenModalAndShadow() {
        ScanResult r = engine.scan(driver(), ScanOptions.inspector());

        // innerText of a non-rendered element falls back to textContent, so text is available
        ElementInfo cancel = r.elements().stream()
                .filter(e -> e.text().equals("Отмена"))
                .findFirst().orElseThrow();
        assertThat(cancel.visible()).isFalse();
        assertThat(cancel.container()).isNotNull();
        assertThat(cancel.container().isModal()).isTrue();
        assertThat(cancel.container().title()).isEqualTo("Удалить заказ?");

        assertThat(r.elements()).anyMatch(ElementInfo::inShadow);
        assertThat(r.containers()).singleElement()
                .satisfies(c -> {
                    assertThat(c.title()).isEqualTo("Удалить заказ?");
                    assertThat(c.visible()).isFalse();
                });
    }

    /** Core contract: every non-fragile selector the engine returns finds exactly that element. */
    @Test
    public void everyGeneratedSelectorResolvesToItsElement() {
        ScanResult r = engine.scan(driver(), ScanOptions.inspector());
        assertThat(r.elements()).hasSizeGreaterThan(15);

        for (ElementInfo e : r.elements()) {
            if (e.inShadow()) continue;
            String css = e.selectors().css().value();
            String xpath = e.selectors().xpath().value();

            List<WebElement> byCss = driver().findElements(By.cssSelector(css));
            List<WebElement> byXpath = driver().findElements(By.xpath(xpath));
            assertThat(byCss).as("css %s", css).hasSize(1);
            assertThat(byXpath).as("xpath %s", xpath).hasSize(1);
            assertThat(byXpath.get(0)).as("css and xpath point to one element: %s | %s", css, xpath)
                    .isEqualTo(byCss.get(0));
        }
    }

    // ── PageObject locators ───────────────────────────────────────────────────

    private static PoLocator css(String s)   { return PoLocator.of(Step.css(s, true)); }
    private static PoLocator xpath(String s) { return PoLocator.of(Step.xpath(s, true)); }

    @Test
    public void locatorsFollowSelenideSemantics() {
        Map<String, PoLocator> locators = new LinkedHashMap<>();
        locators.put("firstOnly", css("tr button"));                                      // $ → first only
        locators.put("all",       PoLocator.of(Step.css("tr button", false)));            // $$ → all
        locators.put("indexed",   PoLocator.of(Step.css("tr", false), Step.index(-1)));   // $$("tr").last()
        locators.put("chain",     PoLocator.of(Step.css("section", true), Step.css("button", true)));
        locators.put("byText",    xpath(".//*[text()[normalize-space(.)='Отмена']]"));
        locators.put("missing",   css(".does-not-exist"));
        locators.put("invalid",   css("[[["));

        Map<String, LocatorMatch> m = engine.matchLocators(driver(), locators);
        assertThat(m.get("firstOnly")).isEqualTo(new LocatorMatch(1, 1));
        assertThat(m.get("all")).isEqualTo(new LocatorMatch(2, 2));
        assertThat(m.get("indexed")).isEqualTo(new LocatorMatch(1, 1));
        assertThat(m.get("chain")).isEqualTo(new LocatorMatch(1, 1));
        assertThat(m.get("byText")).isEqualTo(new LocatorMatch(1, 0));   // in the hidden modal
        assertThat(m.get("missing").isPresent()).isFalse();
        assertThat(m.get("invalid").isInvalid()).isTrue();
    }

    @Test
    public void shadowLocatorsFindElementsInsideShadowRoots() {
        Map<String, PoLocator> locators = Map.of(
                "shadow", PoLocator.of(Step.shadowCss(List.of("#widget"), "button.inner", true)),
                "deep",   PoLocator.of(Step.shadowDeep("button.inner", false)),
                "wrong",  PoLocator.of(Step.shadowCss(List.of("#nope"), "button", true)));
        Map<String, LocatorMatch> m = engine.matchLocators(driver(), locators);
        assertThat(m.get("shadow")).isEqualTo(new LocatorMatch(1, 1));
        assertThat(m.get("deep")).isEqualTo(new LocatorMatch(1, 1));
        assertThat(m.get("wrong").isPresent()).isFalse();

        WebElement inner = (WebElement) ((JavascriptExecutor) driver()).executeScript(
                "return document.getElementById('widget').shadowRoot.querySelector('button')");
        assertThat(engine.resolve(driver(), inner, locators).locatorIds()).containsExactlyInAnyOrder("shadow", "deep");
    }

    @Test
    public void resolveReportsEveryLocatorPointingToElement() {
        Map<String, PoLocator> locators = Map.of(
                "first",  css("tr button"),
                "all",    PoLocator.of(Step.css("tr button", false)),
                "second", PoLocator.of(Step.css("tr button", false), Step.index(1)));

        WebElement secondRowButton = driver().findElement(By.xpath("(//tr)[2]//button"));
        SelectorEngine.Resolution r = engine.resolve(driver(), secondRowButton, locators);
        assertThat(r.locatorIds()).containsExactlyInAnyOrder("all", "second");
        assertThat(r.element()).as("declared: no description needed").isNull();
        assertThat(r.url()).endsWith("/engine-fixture.html");

        WebElement undeclared = driver().findElement(By.id("email"));
        SelectorEngine.Resolution u = engine.resolve(driver(), undeclared, locators);
        assertThat(u.locatorIds()).isEmpty();
        assertThat(u.element().attributes())
                .containsEntry("tag", "input").containsEntry("id", "email")
                .containsKeys("testid", "name", "ariaLabel", "text", "cssPath", "type");
    }

    @Test
    public void optionIsAttributedToItsSelect() {
        WebElement option = driver().findElement(By.cssSelector("#sort option[value=name]"));
        SelectorEngine.Resolution r = engine.resolve(driver(), option, Map.of("sort", css("select#sort")));
        assertThat(r.locatorIds()).containsExactly("sort");
    }

    @Test
    public void scanMarksElementsCoveredByLocators() {
        ScanOptions opts = ScanOptions.coverage(null, List.of())
                .withLocators(Map.of("save", css("[data-testid=save-order]")));
        ScanResult r = engine.scan(driver(), opts);
        assertThat(r.locators().get("save")).isEqualTo(new LocatorMatch(1, 1));
        assertThat(r.elements()).filteredOn(e -> e.locatorIds().contains("save"))
                .singleElement().satisfies(e -> assertThat(e.tag()).isEqualTo("button"));
        assertThat(r.elements()).filteredOn(e -> e.attr("id").equals("email"))
                .singleElement().satisfies(e -> {
                    assertThat(e.locatorIds()).isEmpty();
                    assertThat(e.visible()).isTrue();
                    assertThat(e.attr("cssPath")).isNotBlank();
                });
    }

    // ── describe / count / install ────────────────────────────────────────────

    @Test
    public void describeKeepsElementKeyResolverContract() {
        ElementInfo d = engine.describe(driver(), driver().findElement(By.cssSelector("[data-testid=save-order]")));
        assertThat(d.attributes())
                .containsEntry("tag", "button")
                .containsEntry("testid", "save-order")
                .containsEntry("testidAttr", "data-testid")
                .containsEntry("text", "Сохранить")
                .containsKeys("id", "name", "ariaLabel", "cssPath", "type");
        assertThat(d.visible()).isTrue();
        assertThat(d.rect().width()).isPositive();
    }

    @Test
    public void countSupportsCssXpathAndInvalid() {
        assertThat(engine.count(driver(), "button")).isGreaterThan(5);
        assertThat(engine.count(driver(), "//button[normalize-space()='Удалить']")).isEqualTo(2);
        assertThat(engine.count(driver(), "[[[")).isEqualTo(-1);
        assertThat(engine.count(driver(), "//[")).isEqualTo(-1);
    }

    @Test
    public void reinstallsAfterNavigationAndOnStaleVersion() {
        assertThat(engine.count(driver(), "#email")).isEqualTo(1);
        Selenide.open(fixtureUrl);   // fresh document: engine gone
        assertThat(engine.count(driver(), "#email")).isEqualTo(1);
        ((JavascriptExecutor) driver()).executeScript("window.__uicov.version = 'stale'");
        assertThat(engine.count(driver(), "#email")).isEqualTo(1);
        assertThat(((JavascriptExecutor) driver()).executeScript("return window.__uicov.version"))
                .isEqualTo(engine.version());
    }
}
