package ru.negorkin.uicoverage.core.report;

import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PageObject quality hints from the coverage data:
 * <ul>
 *   <li>fragile locators — positional / index / absolute / long chains / generated ids and classes;</li>
 *   <li>duplicates — several fields locating the same node (seen by the DOM scan);</li>
 *   <li>dead fields — the page was opened, the element never rendered;</li>
 *   <li>ghost candidates — undeclared elements tests touch, most used first, with a ready selector;</li>
 *   <li>data-testid candidates — fields with {@code @UiElement(suggestedTestId)} whose locator does not use it yet:
 *       neither a stable locator nor a parent block identifies the element.</li>
 * </ul>
 */
public final class QualityAnalyzer {

    private static final Pattern POSITIONAL   = Pattern.compile(":nth-(of-type|child|last-child|last-of-type)\\(|:eq\\(");
    private static final Pattern INDEX_STEP   = Pattern.compile(">> \\[-?\\d+]");
    private static final Pattern XPATH_INDEX  = Pattern.compile("\\[\\d+]");
    private static final Pattern GENERATED_ID = Pattern.compile(
            "#(ember\\d+|mat-[\\w-]*\\d+|[\\w-]*\\d{4,}[\\w-]*)|\\[id=[\"']?ember\\d+");
    /** An id value in a locator: {@code #x} (CSS, possibly escaped), {@code [id='x']}, {@code @id='x'}, {@code byId("x")}. */
    private static final Pattern ID_VALUE = Pattern.compile(
            "#((?:\\\\.|[\\w«»-]|:(?=[\\w«»]))+)|\\[id\\s*=\\s*[\"']?([^\"'\\]]+)|@id\\s*=\\s*[\"']([^\"']+)|\\bid\\(\\s*\"([^\"]+)\"");
    private static final Pattern GENERATED_CLASS = Pattern.compile(
            "\\.(css-[a-z0-9]{5,}|sc-[A-Za-z0-9]{4,}|jss\\d+|[A-Za-z]+_[A-Za-z]+__[A-Za-z0-9_-]{5,}|[\\w-]*\\d{4,}[\\w-]*)\\b");
    static final int MAX_CHAIN = 4;

    private QualityAnalyzer() {}

    public static List<QualityHint> analyze(CoverageInventory inventory, List<CoverageEntry> all) {
        List<QualityHint> out = new ArrayList<>();
        Set<PageKey> visited = inventory.visitedPages();

        for (CoverageEntry e : all) {
            if (!e.isInPageObject()) continue;
            String locator = e.getLocator();
            String testId = e.getSuggestedTestId();
            if (testId != null && (locator == null || !locator.contains(testId))) {
                out.add(new QualityHint(QualityHint.Kind.NEEDS_TESTID, e.getKey().getPageKey().getTemplate(),
                        e.getDisplayName(), e.getDeclaredIn() == null ? List.of() : List.of(e.getDeclaredIn()),
                        e.getDeclaredAt(), "data-testid=\"" + testId + "\"",
                        "Нужен data-testid: у элемента нет ни уникального локатора, ни родительского блока. "
                                + "Попросить разработчиков добавить data-testid=\"" + testId + "\"."));
                continue;      // the fragile fallback locator is the reason — no separate FRAGILE hint
            }
            if (locator != null) {
                List<String> reasons = fragileReasons(locator);
                if (!reasons.isEmpty()) {
                    out.add(hint(QualityHint.Kind.FRAGILE_LOCATOR, e, locator,
                            "Хрупкий локатор: " + String.join("; ", reasons) + ". Лучше data-testid или стабильный атрибут."));
                }
            }
            boolean pageOpened = e.getKey().getPageKey().equals(PageKey.GLOBAL) ? !visited.isEmpty()
                    : visited.contains(e.getKey().getPageKey());
            if (e.isNeverInDom() && pageOpened && !"dynamic".equals(e.getSelectorResolution())) {
                out.add(hint(QualityHint.Kind.DEAD_FIELD, e, locator,
                        "Страница открывалась, а элемент ни разу не отрисовался: устаревший локатор, "
                                + "условный рендер или поле больше не нужно."));
            }
        }

        inventory.duplicates().forEach((page, groups) -> {
            for (List<String> fields : groups) {
                CoverageEntry first = all.stream().filter(x -> fields.get(0).equals(x.getDeclaredIn())
                        && x.getKey().getPageKey().equals(page)).findFirst().orElse(null);
                out.add(new QualityHint(QualityHint.Kind.DUPLICATE, page.getTemplate(),
                        first != null ? first.getDisplayName() : fields.get(0), fields,
                        first != null ? first.getDeclaredAt() : null, first != null ? first.getLocator() : null,
                        "Поля указывают на один и тот же элемент: " + String.join(", ", fields) + "."));
            }
        });

        out.sort(Comparator.comparing(QualityHint::kind).thenComparing(QualityHint::page)
                .thenComparing(h -> String.valueOf(h.element())));

        // ghost candidates last, most used first (by number of tests, then touches)
        all.stream().filter(CoverageEntry::isGhost)
                .sorted(Comparator.comparingInt((CoverageEntry e) -> e.getTests().size()).reversed()
                        .thenComparing(Comparator.comparingInt(CoverageEntry::getInteractionCount).reversed()))
                .forEach(e -> {
                    String suggestion = e.getSuggestedCss() != null ? e.getSuggestedCss()
                            : e.getSuggestedXpath() != null ? e.getSuggestedXpath() : e.getKey().getSelector().getCanonical();
                    out.add(new QualityHint(QualityHint.Kind.GHOST_CANDIDATE, e.getKey().getPageKey().getTemplate(),
                            e.getDisplayName(), List.of(), null, suggestion,
                            "Тесты трогают элемент, которого нет в PageObject (тестов: " + e.getTests().size()
                                    + ", касаний: " + e.getInteractionCount() + "). Кандидат в PageObject."));
                });
        return out;
    }

    /** Why a locator is fragile; empty if it is fine. */
    public static List<String> fragileReasons(String locator) {
        List<String> r = new ArrayList<>();
        if (POSITIONAL.matcher(locator).find()) r.add("позиция в DOM (nth-…)");
        if (INDEX_STEP.matcher(locator).find()) r.add("индекс в коллекции");
        if (locator.startsWith("/html") || locator.startsWith("/body") || locator.startsWith("(/html")) r.add("абсолютный XPath");
        else if (isXPath(locator) && XPATH_INDEX.matcher(locator).find()) r.add("позиционный XPath");
        if (GENERATED_ID.matcher(locator).find() || hasGeneratedIdValue(locator)) r.add("сгенерированный id");
        if (GENERATED_CLASS.matcher(locator).find()) r.add("сгенерированный класс");
        if (!isXPath(locator) && chainLength(locator) > MAX_CHAIN) r.add("длинная цепочка CSS (" + chainLength(locator) + " уровней)");
        return r;
    }

    /** Any id in the locator generated by a framework ({@code #_r_1_}, {@code #\:r1\:}, {@code @id='_r_a_'}). */
    private static boolean hasGeneratedIdValue(String locator) {
        Matcher m = ID_VALUE.matcher(locator);
        while (m.find()) {
            for (int g = 1; g <= m.groupCount(); g++) {
                String v = m.group(g);
                if (v == null) continue;
                String id = v.replaceAll("\\\\(.)", "$1");
                // a pseudo-class ends the id: "#_r_1_:focus" — ":r1:-label" keeps its delimiter, ":focus" here does not
                if (ElementKeyResolver.isGeneratedId(id)
                        || ElementKeyResolver.isGeneratedId(id + (id.startsWith(":") ? ":" : ""))) return true;
            }
        }
        return false;
    }

    private static boolean isXPath(String s) {
        return s.startsWith("/") || s.startsWith("(") || s.startsWith("./");
    }

    /** Number of compound selectors in a CSS chain (whitespace / > / + / ~ outside brackets and quotes). */
    static int chainLength(String css) {
        int parts = 1, depth = 0;
        boolean quote = false, sep = false;
        for (char c : css.toCharArray()) {
            if (c == '"' || c == '\'') quote = !quote;
            if (quote) continue;
            if (c == '[' || c == '(') depth++;
            if (c == ']' || c == ')') depth--;
            boolean isSep = depth == 0 && (c == ' ' || c == '>' || c == '+' || c == '~');
            if (isSep) sep = true;
            else if (sep) { parts++; sep = false; }
        }
        return parts;
    }

    private static QualityHint hint(QualityHint.Kind kind, CoverageEntry e, String locator, String message) {
        return new QualityHint(kind, e.getKey().getPageKey().getTemplate(), e.getDisplayName(),
                e.getDeclaredIn() == null ? List.of() : List.of(e.getDeclaredIn()), e.getDeclaredAt(),
                locator != null ? locator : e.getKey().getSelector().getCanonical(), message);
    }
}
