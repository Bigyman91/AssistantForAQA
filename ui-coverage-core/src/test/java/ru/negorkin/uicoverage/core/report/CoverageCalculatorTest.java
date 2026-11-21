package ru.negorkin.uicoverage.core.report;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;

import static org.assertj.core.api.Assertions.*;

public class CoverageCalculatorTest {

    private static final PageKey PAGE = new PageKey("/orders/{id}");

    private CoverageInventory buildInventory() {
        CoverageInventory inv = new CoverageInventory();
        // 10 elements declared in PageObject
        for (int i = 1; i <= 10; i++) {
            Selector sel = Selector.fromString("[data-testid=\"el-" + i + "\"]");
            DiscoveredElement po = DiscoveredElement.builder(PAGE, sel, Origin.PAGE_OBJECT)
                    .displayName("Element " + i)
                    .declaredIn("OrderPage#el" + i)
                    .build();
            inv.merge(po, Origin.PAGE_OBJECT);
        }
        // DOM scan sees all 10
        for (int i = 1; i <= 10; i++) {
            Selector sel = Selector.fromString("[data-testid=\"el-" + i + "\"]");
            DiscoveredElement dom = DiscoveredElement.builder(PAGE, sel, Origin.DOM_SCAN).build();
            inv.merge(dom, Origin.DOM_SCAN);
        }
        // Test interacts with 4 elements
        for (int i = 1; i <= 4; i++) {
            ElementKey key = new ElementKey(PAGE, Selector.fromString("[data-testid=\"el-" + i + "\"]"));
            inv.markTouched(key, InteractionType.INTERACTED);
        }
        // Test verifies 2 of those 4
        for (int i = 1; i <= 2; i++) {
            ElementKey key = new ElementKey(PAGE, Selector.fromString("[data-testid=\"el-" + i + "\"]"));
            inv.markTouched(key, InteractionType.VERIFIED);
        }
        return inv;
    }

    @Test
    void interaction_percent_is_40_when_4_of_10_interacted() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        PageCoverage page = report.getPages().get(0);
        assertThat(page.interactionPercent()).isEqualTo(40.0);
    }

    @Test
    void verification_percent_is_20_when_2_of_10_verified() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        PageCoverage page = report.getPages().get(0);
        assertThat(page.verificationPercent()).isEqualTo(20.0);
    }

    @Test
    void uncovered_declared_count_is_6() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        PageCoverage page = report.getPages().get(0);
        assertThat(page.getPageObjectOnlyUntouched()).isEqualTo(6);
    }

    @Test
    void summary_untouched_declared_is_6() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        assertThat(report.getSummary().getUntouchedDeclared()).isEqualTo(6);
    }

    @Test
    void ghost_count_is_zero_when_all_elements_declared_in_po() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        assertThat(report.getSummary().getGhostObserved()).isZero();
    }

    @Test
    void ghost_element_detected_when_touched_but_not_in_pageobject() {
        CoverageInventory inv = new CoverageInventory();
        PageKey page = new PageKey("/p");
        ElementKey ghost = new ElementKey(page, Selector.fromString("#unexpected-btn"));

        // DOM scan finds it
        inv.merge(DiscoveredElement.builder(page, ghost.getSelector(), Origin.DOM_SCAN).build(),
                Origin.DOM_SCAN);
        // test touches it
        inv.markTouched(ghost, InteractionType.INTERACTED);

        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(inv);

        assertThat(report.getSummary().getGhostObserved()).isEqualTo(1);
    }

    @Test
    void threshold_checker_passes_when_coverage_above_thresholds() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        // 40% interaction; set threshold below that
        CoverageThresholdChecker checker = new CoverageThresholdChecker(50, 30, true);
        // pages 100% (1 visited out of 1 known) > 50%, elements 40% > 30% → pass
        assertThatNoException().isThrownBy(() -> checker.check(report));
    }

    @Test
    void threshold_checker_throws_when_fail_on_threshold_true_and_breach() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        CoverageThresholdChecker checker = new CoverageThresholdChecker(80, 80, true);
        assertThatThrownBy(() -> checker.check(report))
                .isInstanceOf(CoverageThresholdException.class)
                .hasMessageContaining("threshold");
    }

    @Test
    void threshold_checker_does_not_throw_when_fail_on_threshold_false() {
        CoverageCalculator calc = new CoverageCalculator(1);
        CoverageReport report = calc.calculate(buildInventory());

        CoverageThresholdChecker checker = new CoverageThresholdChecker(80, 80, false);
        assertThatNoException().isThrownBy(() -> checker.check(report));
    }
}
