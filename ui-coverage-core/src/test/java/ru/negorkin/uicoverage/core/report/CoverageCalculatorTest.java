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

    @Test
    public void weightedInteractionCountsElementsNotPages() {
        CoverageInventory inv = new CoverageInventory();
        PageKey small = new PageKey("/small"), big = new PageKey("/big");
        Selector a = Selector.ofId("a");
        inv.merge(DiscoveredElement.builder(small, a, Origin.PAGE_OBJECT).build(), Origin.PAGE_OBJECT);
        inv.markTouched(new ElementKey(small, a), InteractionType.INTERACTED);
        for (String id : new String[]{"b", "c", "d"}) {
            inv.merge(DiscoveredElement.builder(big, Selector.ofId(id), Origin.PAGE_OBJECT).build(), Origin.PAGE_OBJECT);
        }
        CoverageReport.Summary s = new CoverageCalculator(2).calculate(inv).getSummary();
        assertThat(s.getInteractionPercent()).as("average over pages: (100 + 0) / 2").isEqualTo(50.0);
        assertThat(s.getInteractionPercentWeighted()).as("1 of 4 elements").isEqualTo(25.0);
    }

    @Test
    public void unmappedPageObjectsAppearInReports() throws java.io.IOException {
        CoverageReport report = new CoverageCalculator(1).calculate(buildInventory())
                .withUnmappedPageObjects(java.util.List.of("ru.example.HelperWidget"));
        assertThat(report.getUnmappedPageObjects()).containsExactly("ru.example.HelperWidget");
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("uicov-html");
        String html = java.nio.file.Files.readString(new HtmlReportWriter(dir).write(report));
        assertThat(html).contains("unmapped", "ru.example.HelperWidget", "взвешенно")
                        .doesNotContain("threshold 60%");
    }

    /** Regression: visiting pages outside known-pages gave "600%" page coverage. */
    @Test
    public void pagesOutsideKnownListDoNotInflatePageCoverage() {
        CoverageInventory inv = new CoverageInventory();
        for (String p : new String[]{"/catalog", "/frames", "/states"}) inv.markPageVisited(new PageKey(p));

        CoverageReport.Summary byList = new CoverageCalculator(java.util.List.of("/catalog", "/login")).calculate(inv).getSummary();
        assertThat(byList.getVisitedPages()).isEqualTo(1);
        assertThat(byList.getTotalPages()).isEqualTo(2);
        assertThat(byList.getPagesCoveragePercent()).isEqualTo(50.0);

        CoverageReport.Summary byCount = new CoverageCalculator(1).calculate(inv).getSummary();
        assertThat(byCount.getPagesCoveragePercent()).as("count-only constructor never exceeds 100%").isEqualTo(100.0);
    }
}
