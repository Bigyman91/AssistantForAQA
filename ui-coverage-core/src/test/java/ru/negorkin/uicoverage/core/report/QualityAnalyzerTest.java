package ru.negorkin.uicoverage.core.report;

import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.CoverageRecorder;
import ru.negorkin.uicoverage.core.model.*;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class QualityAnalyzerTest {

    private static final PageKey OPENED = new PageKey("/orders");
    private static final PageKey NEVER_OPENED = new PageKey("/admin");

    @AfterMethod(alwaysRun = true)
    public void clear() {
        CoverageRecorder.clearCurrentTest();
    }

    @Test
    public void fragileLocatorReasons() {
        assertThat(QualityAnalyzer.fragileReasons("ul > li:nth-of-type(3) > a")).containsExactly("позиция в DOM (nth-…)");
        assertThat(QualityAnalyzer.fragileReasons(".product .buy >> [1]")).containsExactly("индекс в коллекции");
        assertThat(QualityAnalyzer.fragileReasons("/html/body/div[2]/button")).containsExactly("абсолютный XPath");
        assertThat(QualityAnalyzer.fragileReasons("(//button[normalize-space()='OK'])[2]")).containsExactly("позиционный XPath");
        assertThat(QualityAnalyzer.fragileReasons("#:r1:")).containsExactly("сгенерированный id");
        // React 19 useId: escaped id in a CSS selector, id in XPath, and the coverage "suggestion" forms
        assertThat(QualityAnalyzer.fragileReasons("#_r_1_")).containsExactly("сгенерированный id");
        assertThat(QualityAnalyzer.fragileReasons("#\\:r1\\:")).containsExactly("сгенерированный id");
        assertThat(QualityAnalyzer.fragileReasons("//input[@id='_r_10_']")).containsExactly("сгенерированный id");
        assertThat(QualityAnalyzer.fragileReasons("[id=\"_r_1_\"]")).containsExactly("сгенерированный id");
        assertThat(QualityAnalyzer.fragileReasons("#email")).isEmpty();
        assertThat(QualityAnalyzer.fragileReasons("//input[@id='username']")).isEmpty();
        assertThat(QualityAnalyzer.fragileReasons("#ember1234")).containsExactly("сгенерированный id");
        assertThat(QualityAnalyzer.fragileReasons("button.css-1x2y3z")).containsExactly("сгенерированный класс");
        assertThat(QualityAnalyzer.fragileReasons(".Button_root__a8f3k")).containsExactly("сгенерированный класс");
        assertThat(QualityAnalyzer.fragileReasons("main div section form .row button"))
                .containsExactly("длинная цепочка CSS (6 уровней)");

        for (String fine : List.of("[data-testid=\"save\"]", "#email", "[name=query]", ".search-form button.btn-primary",
                "//button[normalize-space()='Сохранить']", "[data-qa=filters] >> input[type=checkbox]",
                "input[placeholder=\"a b c d e f\"]")) {
            assertThat(QualityAnalyzer.fragileReasons(fine)).as(fine).isEmpty();
        }
    }

    @Test
    public void chainLengthIgnoresBracketsAndQuotes() {
        assertThat(QualityAnalyzer.chainLength("a > b + c ~ d e")).isEqualTo(5);
        assertThat(QualityAnalyzer.chainLength("input[placeholder='a > b c']")).isEqualTo(1);
        assertThat(QualityAnalyzer.chainLength("li:not(.a .b)")).isEqualTo(1);
    }

    @Test
    public void deadFieldsDuplicatesAndGhostCandidates() {
        CoverageInventory inv = new CoverageInventory();
        PoLocator loc = PoLocator.of(PoLocator.Step.css(".promo-close", true));
        inv.merge(DiscoveredElement.builder(OPENED, loc.toSelector(), Origin.PAGE_OBJECT).displayName("Promo close")
                .declaredIn("OrderPage#promo").locator(loc).build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(NEVER_OPENED, Selector.ofId("x"), Origin.PAGE_OBJECT).displayName("Admin x")
                .declaredIn("AdminPage#x").build(), Origin.PAGE_OBJECT);
        inv.markPageVisited(OPENED);
        inv.recordDuplicate(OPENED, List.of("OrderPage#a", "OrderPage#b"));

        CoverageRecorder.setCurrentTest("T#1");
        inv.markTouched(new ElementKey(OPENED, Selector.ofId("rare")), InteractionType.INTERACTED);
        inv.markTouched(new ElementKey(OPENED, Selector.ofId("popular")), InteractionType.INTERACTED);
        CoverageRecorder.setCurrentTest("T#2");
        inv.markTouched(new ElementKey(OPENED, Selector.ofId("popular")), InteractionType.INTERACTED);
        inv.get(new ElementKey(OPENED, Selector.ofId("popular"))).orElseThrow().setSuggestion("button.popular", null);

        List<QualityHint> hints = QualityAnalyzer.analyze(inv, inv.allEntries());

        assertThat(hints).filteredOn(h -> h.kind() == QualityHint.Kind.DEAD_FIELD)
                .extracting(QualityHint::element).as("only on opened pages").containsExactly("Promo close");
        assertThat(hints).filteredOn(h -> h.kind() == QualityHint.Kind.DUPLICATE).singleElement()
                .satisfies(h -> assertThat(h.fields()).containsExactly("OrderPage#a", "OrderPage#b"));
        List<QualityHint> ghosts = hints.stream().filter(h -> h.kind() == QualityHint.Kind.GHOST_CANDIDATE).toList();
        assertThat(ghosts).extracting(QualityHint::locator).as("most used first").containsExactly("button.popular", "#rare");
        assertThat(hints.get(hints.size() - 1).kind()).isEqualTo(QualityHint.Kind.GHOST_CANDIDATE);

        CoverageReport report = new CoverageCalculator(List.of("/orders")).calculate(inv);
        assertThat(report.getQuality()).hasSameSizeAs(hints);
    }

    @Test
    public void dataTestIdCandidatesUntilTheLocatorUsesIt() {
        CoverageInventory inv = new CoverageInventory();
        PoLocator fragile = PoLocator.of(PoLocator.Step.xpath("(//button[normalize-space()='Экспорт'])[2]", true));
        inv.merge(DiscoveredElement.builder(OPENED, fragile.toSelector(), Origin.PAGE_OBJECT).displayName("Экспорт")
                .declaredIn("OrdersPage#export2").declaredAt("OrdersPage.java:40").locator(fragile)
                .suggestedTestId("eksport-button-2").build(), Origin.PAGE_OBJECT);
        PoLocator fixed = PoLocator.of(PoLocator.Step.xpath("//button[@data-testid='eksport-button']", true));
        inv.merge(DiscoveredElement.builder(OPENED, fixed.toSelector(), Origin.PAGE_OBJECT).displayName("Экспорт 1")
                .declaredIn("OrdersPage#export1").locator(fixed)
                .suggestedTestId("eksport-button").build(), Origin.PAGE_OBJECT);
        inv.markPageVisited(OPENED);

        List<QualityHint> hints = QualityAnalyzer.analyze(inv, inv.allEntries());

        assertThat(hints).filteredOn(h -> h.kind() == QualityHint.Kind.NEEDS_TESTID).singleElement().satisfies(h -> {
            assertThat(h.element()).isEqualTo("Экспорт");
            assertThat(h.locator()).isEqualTo("data-testid=\"eksport-button-2\"");
            assertThat(h.declaredAt()).isEqualTo("OrdersPage.java:40");
            assertThat(h.fields()).containsExactly("OrdersPage#export2");
        });
        assertThat(hints).as("the candidate is not reported as a fragile locator too")
                .noneMatch(h -> h.kind() == QualityHint.Kind.FRAGILE_LOCATOR && h.element().equals("Экспорт"));
    }
}
