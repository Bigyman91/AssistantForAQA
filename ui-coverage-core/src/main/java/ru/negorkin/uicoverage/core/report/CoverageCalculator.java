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

    public CoverageCalculator(int knownPagesTotal) {
        this.knownPagesTotal = knownPagesTotal;
    }

    public CoverageReport calculate(CoverageInventory inventory) {
        List<CoverageEntry> all = inventory.allEntries();

        // group by page
        Map<PageKey, List<CoverageEntry>> byPage = all.stream()
                .collect(Collectors.groupingBy(e -> e.getKey().getPageKey()));

        List<PageCoverage> pages = byPage.entrySet().stream()
                .map(en -> new PageCoverage(en.getKey().getTemplate(), en.getValue()))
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

        int totalPages = knownPagesTotal > 0 ? knownPagesTotal : byPage.size();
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
                round(weighted(all, InteractionType.INTERACTED)), round(weighted(all, InteractionType.VERIFIED))
        );

        return new CoverageReport(Instant.now(), summary, pages, weak);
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
