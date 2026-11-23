package ru.negorkin.uicoverage.core.report;

import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Computes a {@link CoverageReport} from a {@link CoverageInventory} snapshot.
 */
public class CoverageCalculator {

    private final int knownPagesTotal;
    /** Known page templates; when given, page coverage = visited known pages / known pages. */
    private final Set<PageKey> knownPages;

    /** Only the number of known pages: visited pages are capped at it. Prefer the list constructor. */
    public CoverageCalculator(int knownPagesTotal) {
        this.knownPagesTotal = knownPagesTotal;
        this.knownPages = Set.of();
    }

    public CoverageCalculator(Collection<String> knownPageTemplates) {
        this.knownPages = knownPageTemplates.stream().map(PageKey::new).collect(Collectors.toUnmodifiableSet());
        this.knownPagesTotal = this.knownPages.size();
    }

    public CoverageReport calculate(CoverageInventory inventory) {
        List<CoverageEntry> all = inventory.allEntries();

        // group by page
        Map<PageKey, List<CoverageEntry>> byPage = all.stream()
                .collect(Collectors.groupingBy(e -> e.getKey().getPageKey()));

        List<PageCoverage> pages = byPage.entrySet().stream()
                .map(en -> new PageCoverage(en.getKey().getTemplate(), en.getValue(),
                        inventory.testsOfPage(en.getKey()))
                        .withScreenshot(inventory.screenshot(en.getKey()).orElse(null)))
                .sorted(Comparator.comparing(PageCoverage::getPageKey))
                .toList();

        // summary counters
        int totalDeclared     = (int) all.stream().filter(CoverageEntry::isInPageObject).count();
        int totalObserved     = (int) all.stream().filter(CoverageEntry::isInDom).count();
        int touched           = (int) all.stream().filter(CoverageEntry::isTouched).count();
        int untouchedDeclared = (int) all.stream().filter(CoverageEntry::isUncoveredDeclared).count();
        int ghost             = (int) all.stream().filter(CoverageEntry::isGhost).count();
        int neverInDom        = (int) all.stream().filter(CoverageEntry::isNeverInDom).count();

        int visitedPages = inventory.visitedPages().size();
        if (visitedPages == 0) {
            // Fallback: derive from touched elements when page-visit tracking wasn't wired.
            visitedPages = (int) byPage.values().stream()
                    .filter(entries -> entries.stream().anyMatch(CoverageEntry::isTouched))
                    .count();
        }

        if (!knownPages.isEmpty()) {
            // pages outside the known list are reported, but do not count towards page coverage
            visitedPages = (int) inventory.visitedPages().stream().filter(knownPages::contains).count();
        }
        int totalPages = knownPagesTotal > 0 ? knownPagesTotal : byPage.size();
        visitedPages = Math.min(visitedPages, Math.max(totalPages, 0));
        double pagesPercent    = totalPages == 0 ? 0.0 : (visitedPages * 100.0) / totalPages;
        double interactPct     = pages.stream().mapToDouble(PageCoverage::interactionPercent)
                                       .average().orElse(0.0);
        double verifyPct       = pages.stream().mapToDouble(PageCoverage::verificationPercent)
                                       .average().orElse(0.0);

        // weak elements: no testid, no stable id
        List<ElementCoverage> weak = all.stream()
                .filter(e -> {
                    SelectorType t = e.getKey().getSelector().getType();
                    return t == SelectorType.CSS || t == SelectorType.TAG_TEXT || t == SelectorType.FIELD_NAME;
                })
                .map(ElementCoverage::new)
                .toList();

        CoverageReport.Summary summary = new CoverageReport.Summary(
                totalPages, visitedPages,
                totalDeclared, totalObserved,
                touched, untouchedDeclared,
                ghost, neverInDom,
                round(pagesPercent), round(interactPct), round(verifyPct),
                round(weighted(all, InteractionType.INTERACTED)), round(weighted(all, InteractionType.VERIFIED)),
                all.stream().mapToInt(e -> e.getExpectedStates().size()).sum(),
                all.stream().mapToInt(e -> e.getExpectedStates().size() - e.getMissingStates().size()).sum()
        );

        return new CoverageReport(Instant.now(), summary, pages, weak, tests(inventory, all),
                QualityAnalyzer.analyze(inventory, all));
    }

    /** Element ↔ test relation seen from the tests: pages opened, elements touched. */
    private static List<TestCoverage> tests(CoverageInventory inventory, List<CoverageEntry> all) {
        Map<String, List<TestCoverage.Touch>> touches = new TreeMap<>();
        for (CoverageEntry e : all) {
            e.getTests().forEach((test, level) -> touches.computeIfAbsent(test, t -> new ArrayList<>())
                    .add(new TestCoverage.Touch(e.getKey().getPageKey().getTemplate(), e.getDisplayName(),
                            e.getDeclaredIn(), level.name(), e.isGhost())));
        }
        Map<String, Set<String>> pagesByTest = new TreeMap<>();
        for (PageKey page : inventory.visitedPages()) {
            for (String test : inventory.testsOfPage(page)) {
                pagesByTest.computeIfAbsent(test, t -> new TreeSet<>()).add(page.getTemplate());
            }
        }
        Set<String> ids = new TreeSet<>(touches.keySet());
        ids.addAll(pagesByTest.keySet());
        List<TestCoverage> out = new ArrayList<>();
        for (String id : ids) {
            List<TestCoverage.Touch> t = new ArrayList<>(touches.getOrDefault(id, List.of()));
            t.sort(Comparator.comparing(TestCoverage.Touch::page).thenComparing(x -> String.valueOf(x.element())));
            out.add(new TestCoverage(id, new ArrayList<>(pagesByTest.getOrDefault(id, Set.of())),
                    (int) t.stream().filter(x -> !x.ghost()).count(),
                    (int) t.stream().filter(x -> x.level().equals(InteractionType.VERIFIED.name())).count(),
                    (int) t.stream().filter(TestCoverage.Touch::ghost).count(),
                    t));
        }
        return out;
    }

    /** Share of all elements touched at least at {@code level}, across pages. */
    private static double weighted(List<CoverageEntry> all, InteractionType level) {
        if (all.isEmpty()) return 0.0;
        long n = all.stream().filter(e -> e.getMaxInteraction() != null && e.getMaxInteraction().isAtLeast(level)).count();
        return n * 100.0 / all.size();
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
