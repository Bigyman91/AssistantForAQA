package ru.negorkin.uicoverage.allure;

import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.PageKey;

import java.util.Comparator;
import java.util.List;

/** Small HTML fragments shown as Allure attachments. */
final class CoverageHtml {

    private CoverageHtml() {}

    /**
     * What one test touched, or null if it touched nothing and opened no page.
     *
     * @param testId {@code com.example.CatalogTest#search}
     */
    static String forTest(CoverageInventory inventory, String testId) {
        List<CoverageEntry> touched = inventory.allEntries().stream()
                .filter(e -> e.getTests().containsKey(testId))
                .sorted(Comparator.comparing((CoverageEntry e) -> e.getKey().getPageKey().getTemplate())
                        .thenComparing(e -> String.valueOf(e.getDisplayName())))
                .toList();
        List<String> pages = inventory.visitedPages().stream()
                .filter(p -> inventory.testsOfPage(p).contains(testId))
                .map(PageKey::getTemplate).sorted().toList();
        if (touched.isEmpty() && pages.isEmpty()) return null;

        long ghosts = touched.stream().filter(CoverageEntry::isGhost).count();
        StringBuilder sb = new StringBuilder("<html><head><meta charset=\"UTF-8\"><style>")
                .append("body{font-family:system-ui,sans-serif;font-size:13px}table{border-collapse:collapse}")
                .append("td,th{border:1px solid #ddd;padding:4px 8px;text-align:left}th{background:#f4f5f7}")
                .append(".g{color:#616161;font-style:italic}code{font-size:12px}</style></head><body>")
                .append("<p>Страницы: ").append(pages.isEmpty() ? "—" : esc(String.join(", ", pages)))
                .append("<br>Элементов тронуто: ").append(touched.size())
                .append(ghosts > 0 ? " (из них призраков — нет в PageObject: " + ghosts + ")" : "").append("</p>");
        if (!touched.isEmpty()) {
            sb.append("<table><tr><th>Страница</th><th>Элемент</th><th>Уровень</th><th>Локатор</th></tr>");
            for (CoverageEntry e : touched) {
                InteractionType level = e.getTests().get(testId);
                String locator = e.getLocator() != null ? e.getLocator()
                        : e.getSuggestedCss() != null ? "предложено: " + e.getSuggestedCss()
                        : e.getKey().getSelector().getCanonical();
                sb.append("<tr").append(e.isGhost() ? " class=\"g\"" : "").append("><td><code>")
                  .append(esc(e.getKey().getPageKey().getTemplate())).append("</code></td><td>")
                  .append(esc(e.getDisplayName())).append(e.isGhost() ? " (призрак)" : "").append("</td><td>")
                  .append(level == InteractionType.VERIFIED ? "проверка" : "взаимодействие").append("</td><td><code>")
                  .append(esc(locator)).append("</code></td></tr>");
            }
            sb.append("</table>");
        }
        return sb.append("</body></html>").toString();
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
