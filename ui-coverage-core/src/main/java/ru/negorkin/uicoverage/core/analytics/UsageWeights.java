package ru.negorkin.uicoverage.core.analytics;

import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.core.report.CoverageReport;
import ru.negorkin.uicoverage.core.report.ElementCoverage;
import ru.negorkin.uicoverage.core.report.PageCoverage;

import java.util.*;

/**
 * Joins analytics with a coverage report: risk = usage × (1 − coverage).
 * Page URLs from the analytics are normalised to templates with the same {@link UrlNormalizer} as the run.
 */
public final class UsageWeights {

    private UsageWeights() {}

    public static UsageReport compute(CoverageReport report, UsageData data, UrlNormalizer normalizer) {
        Map<String, PageCoverage> pages = new HashMap<>();
        report.getPages().forEach(p -> pages.put(p.getPageKey(), p));

        // ── pages ──
        Map<String, Long> views = new LinkedHashMap<>();
        data.pageViews().forEach((url, v) -> views.merge(normalizer.normalizeLiveUrl(url).getTemplate(), v, Long::sum));
        long total = views.values().stream().mapToLong(Long::longValue).sum();
        List<UsageReport.PageUsage> pageUsage = new ArrayList<>();
        double weighted = 0;
        for (var en : views.entrySet()) {
            PageCoverage pc = pages.get(en.getKey());
            double share = total == 0 ? 0 : en.getValue() / (double) total;
            double coverage = pc == null ? 0 : pc.interactionPercent();
            weighted += share * coverage;
            pageUsage.add(new UsageReport.PageUsage(en.getKey(), en.getValue(), round4(share), round1(coverage),
                    pc != null, round4(share * (1 - coverage / 100.0))));
        }
        pageUsage.sort(Comparator.comparingDouble(UsageReport.PageUsage::risk).reversed()
                .thenComparing(Comparator.comparingLong(UsageReport.PageUsage::views).reversed()));

        // ── elements ──
        long totalClicks = data.elements().stream().mapToLong(UsageData.ElementClicks::clicks).sum();
        List<UsageReport.ElementUsage> elementUsage = new ArrayList<>();
        for (UsageData.ElementClicks c : data.elements()) {
            String page = c.page() == null ? null : normalizer.normalizeLiveUrl(c.page()).getTemplate();
            Match m = match(report, page, c.element());
            double share = totalClicks == 0 ? 0 : c.clicks() / (double) totalClicks;
            String state = m == null ? "NOT_FOUND" : m.element.getState();
            boolean covered = "COVERED".equals(state);
            elementUsage.add(new UsageReport.ElementUsage(m != null ? m.page : (page != null ? page : "—"),
                    m != null ? m.element.getDisplayName() : c.element(), m != null ? m.by : "не найден в отчёте",
                    c.clicks(), round4(share), state, round4(covered ? 0 : share)));
        }
        elementUsage.sort(Comparator.comparingDouble(UsageReport.ElementUsage::risk).reversed()
                .thenComparing(Comparator.comparingLong(UsageReport.ElementUsage::clicks).reversed()));

        return new UsageReport(round1(weighted), pageUsage, elementUsage);
    }

    private record Match(String page, ElementCoverage element, String by) {}

    /** testid → locator / selector → #id → display name (case-insensitive); on the given page, else anywhere. */
    private static Match match(CoverageReport report, String page, String key) {
        String k = key.trim();
        for (String how : List.of("testid", "selector", "id", "name")) {
            for (PageCoverage pc : report.getPages()) {
                if (page != null && !pc.getPageKey().equals(page)) continue;
                for (ElementCoverage e : pc.getElements()) {
                    if (matches(e, k, how)) return new Match(pc.getPageKey(), e, how);
                }
            }
        }
        return null;
    }

    private static boolean matches(ElementCoverage e, String k, String how) {
        String canonical = e.getSelectorCanonical();
        return switch (how) {
            case "testid" -> canonical.equals("[data-testid=\"" + k + "\"]")
                    || (e.getLocator() != null && e.getLocator().matches(".*\\[data-(testid|test-id|qa|test|cy)=\"?"
                    + java.util.regex.Pattern.quote(k) + "\"?].*"));
            case "selector" -> k.equals(e.getLocator()) || k.equals(canonical);
            case "id" -> canonical.equals("#" + k) || canonical.equals(k.startsWith("#") ? k : "#" + k);
            case "name" -> e.getDisplayName() != null && e.getDisplayName().equalsIgnoreCase(k);
            default -> false;
        };
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000) / 10000.0;
    }
}
