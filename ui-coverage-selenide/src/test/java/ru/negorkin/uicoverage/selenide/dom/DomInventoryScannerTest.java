package ru.negorkin.uicoverage.selenide.dom;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class DomInventoryScannerTest {

    private static final PageKey PAGE = new PageKey("/fixture");

    private String fixtureUrl;
    private DomInventoryScanner scanner;
    private final PageObjectRegistry registry = new PageObjectRegistry();

    @BeforeClass
    public void setUp() {
        Configuration.browser = "chrome";
        Configuration.headless = true;
        fixtureUrl = getClass().getResource("/engine-fixture.html").toString();

        PoLocator save = PoLocator.of(PoLocator.Step.css("[data-testid=save-order]", true));
        registry.register(new PageObjectElement(new ElementKey(PAGE, save.toSelector()), save, "Fixture#save", "Save"));
        scanner = new DomInventoryScanner(new CoverageInventory(), new ElementKeyResolver(true),
                null, List.of(), new SelectorEngine(), registry);
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
    }

    private static WebDriver driver() {
        return WebDriverRunner.getWebDriver();
    }

    @Test
    public void declaredElementResolvesToItsPageObjectKey() {
        Selenide.open(fixtureUrl);
        WebElement save = driver().findElement(By.cssSelector("[data-testid=save-order]"));
        assertThat(scanner.resolveElements(driver(), PAGE, save))
                .extracting(k -> k.getSelector().getCanonical())
                .containsExactly("[data-testid=\"save-order\"]");
    }

    @Test
    public void undeclaredElementResolvesToAttributeKey() {
        Selenide.open(fixtureUrl);
        WebElement email = driver().findElement(By.id("email"));
        assertThat(scanner.resolveElements(driver(), PAGE, email))
                .extracting(k -> k.getSelector().getCanonical())
                .containsExactly("#email");
    }

    @Test
    public void rescanOnlyWhenDomChanged() {
        CoverageInventory inventory = new CoverageInventory();
        DomInventoryScanner tracking = new DomInventoryScanner(inventory, new ElementKeyResolver(true),
                null, List.of(), new SelectorEngine(), registry);
        tracking.setTrackChanges(true);

        Selenide.open(fixtureUrl);
        tracking.scan(driver(), PAGE);
        assertThat(tracking.rescanIfChanged(driver(), PAGE)).as("nothing changed").isEmpty();

        Selenide.executeJavaScript(
                "var b = document.createElement('button'); b.id = 'late-button'; b.textContent = 'Late';"
                        + "document.body.appendChild(b);");
        assertThat(tracking.rescanIfChanged(driver(), PAGE)).hasValueSatisfying(url -> assertThat(url).endsWith(".html"));
        assertThat(inventory.get(new ElementKey(PAGE, Selector.ofId("late-button"))))
                .hasValueSatisfying(e -> assertThat(e.isInDom()).isTrue());

        assertThat(tracking.rescanIfChanged(driver(), PAGE)).as("changes consumed").isEmpty();
    }

    @Test
    public void duplicateFieldsAreDetectedButCollectionsAreNot() {
        CoverageInventory inventory = new CoverageInventory();
        PageObjectRegistry reg = new PageObjectRegistry();
        PoLocator byId = PoLocator.of(PoLocator.Step.css("#email", true));
        PoLocator byType = PoLocator.of(PoLocator.Step.css("input[type=email]", true));
        PoLocator allInputs = PoLocator.of(PoLocator.Step.css("input", false));
        reg.register(new PageObjectElement(new ElementKey(PAGE, byId.toSelector()), byId, "Fixture#email", "Email"));
        reg.register(new PageObjectElement(new ElementKey(PAGE, byType.toSelector()), byType, "Fixture#emailByType", "Email 2"));
        reg.register(new PageObjectElement(new ElementKey(PAGE, allInputs.toSelector()), allInputs, "Fixture#inputs", "Inputs"));

        Selenide.open(fixtureUrl);
        new DomInventoryScanner(inventory, new ElementKeyResolver(true), null, List.of(), new SelectorEngine(), reg)
                .scan(driver(), PAGE);

        assertThat(inventory.duplicates().get(PAGE)).containsExactly(List.of("Fixture#email", "Fixture#emailByType"));
    }

    /** Regression: a reload mid-command used to produce a phantom "unknown" touched entry. */
    @Test
    public void staleElementAfterReloadResolvesToNothing() {
        Selenide.open(fixtureUrl);
        WebElement email = driver().findElement(By.id("email"));
        Selenide.refresh();   // email is now stale
        assertThat(scanner.resolveElements(driver(), PAGE, email)).isEmpty();
    }
}
