package ru.negorkin.uicoverage.core.normalize;

import ru.negorkin.uicoverage.core.model.*;

import java.util.Map;

/**
 * Builds an {@link ElementKey} from raw element attributes gathered by either
 * the PageObject scanner or the DOM scanner.
 *
 * <p>Priority (first non-blank wins):</p>
 * <ol>
 *   <li>data-testid / data-qa / data-test</li>
 *   <li>id (skipped if it matches a known generated-id pattern)</li>
 *   <li>name attribute</li>
 *   <li>aria-label</li>
 *   <li>tag + visible text (truncated to 40 chars)</li>
 *   <li>css-path</li>
 *   <li>Java field name (PageObject fallback only)</li>
 * </ol>
 */
public class ElementKeyResolver {

    /**
     * React {@code useId}: {@code :r1:} (React 18), {@code «r1»} (19.0–19.1), {@code _r_1_} (19.2+);
     * upper-case {@code R} for server-rendered ids. Libraries derive ids from it ({@code _r_1_-label}).
     */
    public static final String REACT_USE_ID = "(?::r[0-9a-z]*:|«r[0-9a-z]*»|_r_[0-9a-z]+_)(?:-[\\w-]*)?";

    /** Regex matching auto-generated id values to skip. */
    private static final java.util.regex.Pattern GENERATED_ID =
            java.util.regex.Pattern.compile(
                    "^(" + REACT_USE_ID + "|ember\\d+|mat-\\w+-\\d+|ng-\\d+|react-\\d+)$",
                    java.util.regex.Pattern.CASE_INSENSITIVE
            );

    private final boolean preferDataTestId;

    public ElementKeyResolver(boolean preferDataTestId) {
        this.preferDataTestId = preferDataTestId;
    }

    /**
     * Resolve from a map of raw attributes typically produced by selector-engine.js (describe).
     * Expected keys: testid, id, name, ariaLabel, tag, text, cssPath.
     */
    public ElementKey fromAttributes(PageKey page, Map<String, String> attrs) {
        Selector sel = resolveSelector(attrs);
        return new ElementKey(page, sel);
    }

    /**
     * Resolve from individual fields — used by the PageObject scanner
     * when it already has parsed field metadata.
     */
    public ElementKey fromParsedField(PageKey page,
                                      String selectorValue,
                                      String fieldName) {
        if (selectorValue != null && !selectorValue.isBlank()) {
            return new ElementKey(page, Selector.fromString(selectorValue));
        }
        // fallback: Java field name
        return new ElementKey(page, Selector.ofFieldName(fieldName));
    }

    // ── private helpers ───────────────────────────────────────────────────────

    private Selector resolveSelector(Map<String, String> a) {
        String testId = first(a, "data-testid", "data-qa", "data-test", "testid");
        if (notBlank(testId) && preferDataTestId) {
            return Selector.ofDataTestId(testId);
        }

        String id = a.get("id");
        if (notBlank(id) && !isGeneratedId(id)) {
            return Selector.ofId(id);
        }

        String name = a.get("name");
        if (notBlank(name)) {
            return Selector.fromString("[name=\"" + name + "\"]");
        }

        String ariaLabel = first(a, "aria-label", "ariaLabel");
        if (notBlank(ariaLabel)) {
            return Selector.fromString("[aria-label=\"" + ariaLabel + "\"]");
        }

        // try testid even if preferDataTestId is false (lower priority)
        if (notBlank(testId)) {
            return Selector.ofDataTestId(testId);
        }

        String tag  = a.getOrDefault("tag",  "");
        String text = a.getOrDefault("text", "");
        if (notBlank(tag) && notBlank(text)) {
            String truncated = text.length() > 40 ? text.substring(0, 40) : text;
            return Selector.fromString(tag + ":text(\"" + truncated + "\")");
        }

        String cssPath = a.get("cssPath");
        if (notBlank(cssPath)) {
            return Selector.fromString(cssPath);
        }

        return Selector.fromString(tag.isBlank() ? "unknown" : tag);
    }

    private static String first(Map<String, String> m, String... keys) {
        for (String k : keys) {
            String v = m.get(k);
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /** Framework-generated id ({@code :r1:}, {@code _r_1_}, {@code ember12}…): not stable, not a name. */
    public static boolean isGeneratedId(String id) {
        return id != null && GENERATED_ID.matcher(id.strip()).matches();
    }
}
