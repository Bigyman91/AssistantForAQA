package ru.negorkin.uicoverage.selenide.engine;

import java.util.List;
import java.util.Map;

/**
 * Description of one DOM element produced by {@code selector-engine.js}.
 *
 * @param attributes string attributes: tag, testid, testidAttr, id, name, ariaLabel, placeholder,
 *                   title, role, type, href, text, cssPath — the input for ElementKeyResolver
 * @param visible    rendered and not hidden by CSS
 * @param inShadow   lives inside a Shadow DOM tree
 * @param rect       page coordinates
 * @param container  nearest container (modal, form, ...), or null
 * @param selectors  generated selectors; null unless requested ({@link ScanOptions#withSelectors()})
 * @param locatorIds ids of requested PageObject locators ({@link ScanOptions#locators()}) matching this element
 * @param structure  record / block / data-testid candidate; inspector scans only, else null
 */
public record ElementInfo(Map<String, String> attributes,
                          boolean visible,
                          boolean inShadow,
                          Rect rect,
                          ContainerInfo container,
                          SelectorSuggestion selectors,
                          List<String> locatorIds,
                          ElementStructure structure) {

    public record Rect(int x, int y, int width, int height) {
        static Rect from(Object raw) {
            if (!(raw instanceof Map<?, ?> m)) return new Rect(0, 0, 0, 0);
            return new Rect(JsValues.integer(m.get("x")), JsValues.integer(m.get("y")),
                            JsValues.integer(m.get("width")), JsValues.integer(m.get("height")));
        }
    }

    public String attr(String name) {
        return attributes.getOrDefault(name, "");
    }

    public String tag() {
        return attr("tag");
    }

    public String text() {
        return attr("text");
    }

    static ElementInfo from(Object raw) {
        if (!(raw instanceof Map<?, ?> m)) return null;
        return new ElementInfo(
                JsValues.stringEntries(m),
                JsValues.bool(m.get("visible")),
                JsValues.bool(m.get("inShadow")),
                Rect.from(m.get("rect")),
                ContainerInfo.from(m.get("container")),
                SelectorSuggestion.from(m.get("selectors")),
                JsValues.strings(m.get("locators")),
                ElementStructure.from(m.get("structure")));
    }
}
