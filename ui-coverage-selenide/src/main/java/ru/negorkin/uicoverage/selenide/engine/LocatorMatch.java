package ru.negorkin.uicoverage.selenide.engine;

import java.util.Map;

/**
 * How a PageObject locator matched on the current page.
 *
 * @param count   matched nodes; -1 if the locator is invalid in the browser
 * @param visible how many of them are rendered
 * @param rect    box of the first rendered match (only when requested), or null
 */
public record LocatorMatch(int count, int visible, ElementInfo.Rect rect) {

    public LocatorMatch(int count, int visible) {
        this(count, visible, null);
    }

    public boolean isInvalid()  { return count < 0; }
    public boolean isPresent()  { return count > 0; }
    public boolean isRendered() { return visible > 0; }

    static LocatorMatch from(Object raw) {
        if (!(raw instanceof Map<?, ?> m)) return new LocatorMatch(0, 0);
        return new LocatorMatch(JsValues.integer(m.get("count")), JsValues.integer(m.get("visible")),
                m.get("rect") == null ? null : ElementInfo.Rect.from(m.get("rect")));
    }
}
