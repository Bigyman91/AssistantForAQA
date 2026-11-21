package ru.negorkin.uicoverage.selenide.engine;

import ru.negorkin.uicoverage.core.model.PoLocator;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Options for {@link SelectorEngine#scan}.
 *
 * @param elementSelector CSS for candidate elements; null → engine default (interactive elements)
 * @param ignoreSelectors elements matching any of these are skipped
 * @param includeHidden   include elements present in DOM but not rendered (closed modals, collapsed menus)
 * @param deep            descend into open Shadow DOM roots
 * @param withSelectors   generate CSS/XPath for each element (slower: verifies each candidate)
 * @param locators        PageObject locators to evaluate on the page, by caller-chosen id
 */
public record ScanOptions(String elementSelector,
                          List<String> ignoreSelectors,
                          boolean includeHidden,
                          boolean deep,
                          boolean withSelectors,
                          Map<String, PoLocator> locators) {

    public ScanOptions {
        ignoreSelectors = ignoreSelectors == null ? List.of() : List.copyOf(ignoreSelectors);
        locators = locators == null ? Map.of() : Map.copyOf(locators);
    }

    /** Visible elements only, no selector generation — what the coverage DOM scan needs. */
    public static ScanOptions coverage(String elementSelector, List<String> ignoreSelectors) {
        return new ScanOptions(elementSelector, ignoreSelectors, false, false, false, Map.of());
    }

    /** Everything incl. hidden elements and Shadow DOM, with selectors — what the inspector needs. */
    public static ScanOptions inspector() {
        return new ScanOptions(null, List.of(), true, true, true, Map.of());
    }

    public ScanOptions withElementSelector(String selector) {
        return new ScanOptions(selector, ignoreSelectors, includeHidden, deep, withSelectors, locators);
    }

    public ScanOptions withIgnore(List<String> ignore) {
        return new ScanOptions(elementSelector, ignore, includeHidden, deep, withSelectors, locators);
    }

    public ScanOptions withLocators(Map<String, PoLocator> locators) {
        return new ScanOptions(elementSelector, ignoreSelectors, includeHidden, deep, withSelectors, locators);
    }

    Map<String, Object> toJs() {
        Map<String, Object> m = new LinkedHashMap<>();
        if (elementSelector != null && !elementSelector.isBlank()) m.put("selector", elementSelector);
        m.put("ignore", ignoreSelectors);
        m.put("includeHidden", includeHidden);
        m.put("deep", deep);
        m.put("withSelectors", withSelectors);
        m.put("locators", JsValues.locators(locators));
        return m;
    }
}
