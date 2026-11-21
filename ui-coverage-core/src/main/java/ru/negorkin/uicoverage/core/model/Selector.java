package ru.negorkin.uicoverage.core.model;

import java.util.Objects;

/**
 * Immutable selector value + type pair.
 *
 * <p>Canonical form is computed once so equals/hashCode are stable across
 * sources (PageObject scanner vs DOM scanner). Rules:</p>
 * <ul>
 *   <li>{@code #foo} and {@code [id="foo"]} both canonicalise to {@code #foo}</li>
 *   <li>Whitespace around combinators is normalised</li>
 *   <li>When {@code preferDataTestid=true} the caller passes type DATA_TESTID directly</li>
 * </ul>
 */
public final class Selector {

    private final String value;
    private final SelectorType type;
    private final String canonical;

    private Selector(String value, SelectorType type, String canonical) {
        this.value     = value;
        this.type      = type;
        this.canonical = canonical;
    }

    // ── factories ────────────────────────────────────────────────────────────

    /**
     * Build from a Selenide {@code $("...")} / {@code $$("...")} argument or
     * any raw CSS/XPath string.
     */
    public static Selector fromString(String raw) {
        Objects.requireNonNull(raw, "selector value must not be null");
        String trimmed = raw.strip();

        if (trimmed.startsWith("//") || trimmed.startsWith("./") || trimmed.startsWith("(//")) {
            return new Selector(trimmed, SelectorType.XPATH, trimmed);
        }

        // data-testid shorthand
        if (trimmed.startsWith("[data-testid=") || trimmed.startsWith("[data-testid=\"")) {
            String val = extractAttrValue(trimmed, "data-testid");
            if (val != null) {
                String canon = "[data-testid=\"" + val + "\"]";
                return new Selector(trimmed, SelectorType.DATA_TESTID, canon);
            }
        }

        // id shorthand: #foo  →  #foo (canonical)
        if (trimmed.startsWith("#") && !trimmed.contains(" ") && !trimmed.contains(".")) {
            return new Selector(trimmed, SelectorType.ID, trimmed);
        }
        // [id="foo"] or [id='foo']  →  #foo
        if (trimmed.startsWith("[id=") || trimmed.startsWith("[id=\"") || trimmed.startsWith("[id='")) {
            String id = extractAttrValue(trimmed, "id");
            if (id != null) {
                return new Selector(trimmed, SelectorType.ID, "#" + id);
            }
        }

        // normalise CSS whitespace
        String canon = trimmed.replaceAll("\\s*>\\s*", " > ")
                              .replaceAll("\\s*\\+\\s*", " + ")
                              .replaceAll("\\s*~\\s*", " ~ ")
                              .replaceAll("\\s{2,}", " ");
        return new Selector(trimmed, SelectorType.CSS, canon);
    }

    public static Selector ofId(String id) {
        Objects.requireNonNull(id);
        return new Selector("#" + id, SelectorType.ID, "#" + id);
    }

    public static Selector ofDataTestId(String testId) {
        Objects.requireNonNull(testId);
        String canon = "[data-testid=\"" + testId + "\"]";
        return new Selector(canon, SelectorType.DATA_TESTID, canon);
    }

    /** Rebuild a selector exactly as it was (raw snapshots of forked runs). */
    public static Selector restore(String value, SelectorType type, String canonical) {
        return new Selector(Objects.requireNonNull(value), Objects.requireNonNull(type), Objects.requireNonNull(canonical));
    }

    public static Selector ofFieldName(String fieldName) {
        Objects.requireNonNull(fieldName);
        return new Selector(fieldName, SelectorType.FIELD_NAME, "field:" + fieldName);
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private static String extractAttrValue(String selector, String attr) {
        // handles [attr=val], [attr="val"], [attr='val']
        String prefix = "[" + attr + "=";
        int start = selector.indexOf(prefix);
        if (start < 0) return null;
        int from = start + prefix.length();
        char first = selector.charAt(from);
        if (first == '"' || first == '\'') {
            int end = selector.indexOf(first, from + 1);
            return end > from ? selector.substring(from + 1, end) : null;
        }
        int end = selector.indexOf(']', from);
        return end > from ? selector.substring(from, end) : null;
    }

    // ── accessors ────────────────────────────────────────────────────────────

    public String getValue()     { return value; }
    public SelectorType getType(){ return type; }
    public String getCanonical() { return canonical; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Selector other)) return false;
        return canonical.equals(other.canonical);
    }

    @Override
    public int hashCode() {
        return canonical.hashCode();
    }

    @Override
    public String toString() {
        return type + ":" + canonical;
    }
}
