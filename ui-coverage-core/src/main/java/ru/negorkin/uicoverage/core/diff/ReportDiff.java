package ru.negorkin.uicoverage.core.diff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.*;

/**
 * Difference between two {@code report.json} files — a base (e.g. the main branch) and the current run.
 * Elements are matched by page + canonical selector.
 *
 * @param lostCoverage    covered in base, not covered now — the regression
 * @param newCoverage     not covered in base, covered now
 * @param newUncovered    PageObject fields new since base and not covered
 * @param newGhosts       touched but undeclared, and not a ghost in base
 * @param removed         PageObject fields present in base, gone now
 * @param interactionDelta weighted interaction % (current − base)
 * @param verificationDelta weighted verification % (current − base)
 * @param pagesDelta      page coverage % (current − base)
 */
public record ReportDiff(List<Item> lostCoverage,
                         List<Item> newCoverage,
                         List<Item> newUncovered,
                         List<Item> newGhosts,
                         List<Item> removed,
                         double interactionDelta,
                         double verificationDelta,
                         double pagesDelta,
                         Summary base,
                         Summary current) {

    /** Tolerance for "the percentage went down" (report values are rounded to 0.1). */
    static final double EPSILON = 0.05;

    /**
     * One element.
     *
     * @param declaredAt {@code path:line} of the PageObject field, null for undeclared elements
     */
    public record Item(String page, String element, String selector, String declaredIn, String declaredAt,
                       String suggestion) {}

    public record Summary(double interactionWeighted, double verificationWeighted, double pages,
                          int declared, int uncovered, int ghosts) {}

    /** Coverage got worse: an element lost coverage, or the weighted interaction percentage dropped. */
    public boolean isRegression() {
        return !lostCoverage.isEmpty() || interactionDelta < -EPSILON;
    }

    // ── computing ────────────────────────────────────────────────────────────

    private static final ObjectMapper JSON = new ObjectMapper();

    public static ReportDiff compare(Path baseReport, Path currentReport) {
        return compare(read(baseReport), read(currentReport));
    }

    static JsonNode read(Path file) {
        try {
            return JSON.readTree(file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read coverage report " + file, e);
        }
    }

    public static ReportDiff compare(JsonNode base, JsonNode current) {
        Map<String, JsonNode> b = elements(base), c = elements(current);
        List<Item> lost = new ArrayList<>(), gained = new ArrayList<>(), newUncovered = new ArrayList<>(),
                newGhosts = new ArrayList<>(), removed = new ArrayList<>();

        c.forEach((key, now) -> {
            JsonNode was = b.get(key);
            String state = state(now);
            if (was == null) {
                if (state.equals("UNCOVERED_DECLARED") || state.equals("NEVER_IN_DOM")) newUncovered.add(item(now));
                if (state.equals("GHOST")) newGhosts.add(item(now));
                return;
            }
            String before = state(was);
            if (before.equals("COVERED") && !state.equals("COVERED") && declared(now)) lost.add(item(now));
            if (!before.equals("COVERED") && state.equals("COVERED")) gained.add(item(now));
            if (state.equals("GHOST") && !before.equals("GHOST")) newGhosts.add(item(now));
        });
        b.forEach((key, was) -> {
            if (!c.containsKey(key) && declared(was)) removed.add(item(was));
        });

        Summary sb = summary(base), sc = summary(current);
        return new ReportDiff(sorted(lost), sorted(gained), sorted(newUncovered), sorted(newGhosts), sorted(removed),
                round(sc.interactionWeighted() - sb.interactionWeighted()),
                round(sc.verificationWeighted() - sb.verificationWeighted()),
                round(sc.pages() - sb.pages()), sb, sc);
    }

    private static Map<String, JsonNode> elements(JsonNode report) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        for (JsonNode page : report.path("pages")) {
            String p = page.path("pageKey").asText();
            for (JsonNode e : page.path("elements")) {
                ((ObjectNode) e).put("_page", p);
                out.put(p + " :: " + e.path("selectorCanonical").asText(), e);
            }
        }
        return out;
    }

    private static Summary summary(JsonNode report) {
        JsonNode s = report.path("summary");
        // reports written before the weighted metric existed: fall back to the per-page average
        double iw = s.has("interactionPercentWeighted") ? s.path("interactionPercentWeighted").asDouble()
                : s.path("interactionPercent").asDouble();
        double vw = s.has("verificationPercentWeighted") ? s.path("verificationPercentWeighted").asDouble()
                : s.path("verificationPercent").asDouble();
        return new Summary(iw, vw, s.path("pagesCoveragePercent").asDouble(), s.path("totalDeclared").asInt(),
                s.path("untouchedDeclared").asInt(), s.path("ghostObserved").asInt());
    }

    private static String state(JsonNode e) {
        return e.path("state").asText();
    }

    private static boolean declared(JsonNode e) {
        for (JsonNode o : e.path("origins")) if (o.asText().equals("PAGE_OBJECT")) return true;
        return false;
    }

    private static Item item(JsonNode e) {
        String locator = text(e, "locator");
        String suggestion = text(e, "suggestedCss") != null ? text(e, "suggestedCss") : text(e, "suggestedXpath");
        return new Item(e.path("_page").asText(), e.path("displayName").asText(),
                locator != null ? locator : e.path("selectorCanonical").asText(),
                text(e, "declaredIn"), text(e, "declaredAt"), suggestion);
    }

    private static String text(JsonNode e, String field) {
        JsonNode v = e.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static List<Item> sorted(List<Item> items) {
        items.sort(Comparator.comparing(Item::page).thenComparing(Item::element));
        return List.copyOf(items);
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    // ── output ───────────────────────────────────────────────────────────────

    /** Markdown for a merge/pull request comment. */
    public String toMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append(isRegression() ? "### ❌ UI-покрытие ухудшилось\n\n" : "### ✅ UI-покрытие не ухудшилось\n\n");
        sb.append("| Метрика | Было | Стало | Δ |\n|---|---|---|---|\n");
        row(sb, "Взаимодействие (взвешенно)", base.interactionWeighted(), current.interactionWeighted(), interactionDelta, "%");
        row(sb, "Проверка (взвешенно)", base.verificationWeighted(), current.verificationWeighted(), verificationDelta, "%");
        row(sb, "Страницы", base.pages(), current.pages(), pagesDelta, "%");
        row(sb, "Не покрыто (поля PO)", base.uncovered(), current.uncovered(), current.uncovered() - base.uncovered(), "");
        row(sb, "Призраки", base.ghosts(), current.ghosts(), current.ghosts() - base.ghosts(), "");
        section(sb, "Потеряно покрытие", lostCoverage);
        section(sb, "Новые непокрытые поля PageObject", newUncovered);
        section(sb, "Новые призраки (тронуты, но нет в PageObject)", newGhosts);
        section(sb, "Новое покрытие", newCoverage);
        section(sb, "Удалённые поля PageObject", removed);
        return sb.toString();
    }

    private static void row(StringBuilder sb, String name, double was, double now, double delta, String unit) {
        String d = (delta > 0 ? "+" : "") + fmt(delta) + unit;
        sb.append("| ").append(name).append(" | ").append(fmt(was)).append(unit).append(" | ")
          .append(fmt(now)).append(unit).append(" | ").append(Math.abs(delta) < EPSILON ? "—" : d).append(" |\n");
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
    }

    private static void section(StringBuilder sb, String title, List<Item> items) {
        if (items.isEmpty()) return;
        sb.append("\n**").append(title).append(": ").append(items.size()).append("**\n\n");
        int shown = 0;
        for (Item i : items) {
            if (shown++ == 50) {
                sb.append("- … и ещё ").append(items.size() - 50).append("\n");
                break;
            }
            sb.append("- `").append(i.page()).append("` — ").append(i.element().replace("|", "\\|"))
              .append(" — `").append(i.selector()).append('`');
            if (i.declaredAt() != null) sb.append(" (").append(i.declaredAt()).append(')');
            else if (i.suggestion() != null) sb.append(" — добавить в PO: `").append(i.suggestion()).append('`');
            sb.append('\n');
        }
    }

    /**
     * GitLab Code Quality report: lost coverage — major, new uncovered fields — minor, new ghosts — info.
     * Located at the PageObject field when known.
     */
    public String toCodeQuality() {
        ArrayNode issues = JsonNodeFactory.instance.arrayNode();
        add(issues, lostCoverage, "ui-coverage/lost", "major", "Покрытие потеряно: ");
        add(issues, newUncovered, "ui-coverage/uncovered", "minor", "Новое поле PageObject не покрыто тестами: ");
        add(issues, newGhosts, "ui-coverage/ghost", "info", "Тесты трогают элемент, которого нет в PageObject: ");
        try {
            return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(issues);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void add(ArrayNode issues, List<Item> items, String check, String severity, String prefix) {
        for (Item i : items) {
            ObjectNode issue = issues.addObject();
            issue.put("description", prefix + i.element() + " (" + i.page() + ", " + i.selector() + ")");
            issue.put("check_name", check);
            issue.put("severity", severity);
            issue.put("fingerprint", Integer.toHexString((check + i.page() + i.selector()).hashCode()));
            ObjectNode location = issue.putObject("location");
            String path = "ui-coverage/report.json";
            int line = 1;
            if (i.declaredAt() != null) {
                int colon = i.declaredAt().lastIndexOf(':');
                path = colon > 0 ? i.declaredAt().substring(0, colon) : i.declaredAt();
                try {
                    line = colon > 0 ? Integer.parseInt(i.declaredAt().substring(colon + 1)) : 1;
                } catch (NumberFormatException ignored) {
                    line = 1;
                }
            }
            location.put("path", path);
            location.putObject("lines").put("begin", line);
        }
    }

    /** Short plain-text summary for logs. */
    public String toText() {
        return String.format(Locale.ROOT,
                "UI coverage vs base: interaction %+.1f%%, verification %+.1f%%, lost %d, new uncovered %d, new ghosts %d, newly covered %d%s",
                interactionDelta, verificationDelta, lostCoverage.size(), newUncovered.size(), newGhosts.size(),
                newCoverage.size(), isRegression() ? " — REGRESSION" : "");
    }
}
