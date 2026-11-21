package ru.negorkin.uicoverage.selenide.engine;

import java.util.List;
import java.util.Map;

/**
 * Best CSS and XPath for one element, each verified in the browser to match exactly that element.
 *
 * @param css         never null; fragile {@code nth-of-type} path as the last resort
 * @param xpath       null for elements inside Shadow DOM (XPath does not cross shadow roots)
 * @param shadowHosts CSS paths of shadow hosts, outermost first; empty for light-DOM elements
 */
public record SelectorSuggestion(Locator css, Locator xpath, List<String> shadowHosts) {

    public boolean inShadow() {
        return !shadowHosts.isEmpty();
    }

    static SelectorSuggestion from(Object raw) {
        if (!(raw instanceof Map<?, ?> m)) return null;
        List<String> hosts = JsValues.list(m.get("shadowHosts")).stream().map(JsValues::str).toList();
        return new SelectorSuggestion(Locator.from(m.get("css")), Locator.from(m.get("xpath")), hosts);
    }
}
