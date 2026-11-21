package ru.negorkin.uicoverage.selenide.engine;

/**
 * A generated selector.
 *
 * @param value    CSS or XPath expression
 * @param strategy how it was built: testid, id, name, aria-label, placeholder, title, alt,
 *                 value, text, label, href, class, type, path
 * @param fragile  true for index / structural fallbacks that break on layout changes
 * @param scoped   true when uniqueness was achieved by prefixing a container (modal, form, ...)
 */
public record Locator(String value, String strategy, boolean fragile, boolean scoped) {

    static Locator from(Object raw) {
        if (!(raw instanceof java.util.Map<?, ?> m)) return null;
        Object v = m.get("value");
        if (v == null) return null;
        return new Locator(
                v.toString(),
                JsValues.str(m.get("strategy")),
                JsValues.bool(m.get("fragile")),
                JsValues.bool(m.get("scoped")));
    }
}
