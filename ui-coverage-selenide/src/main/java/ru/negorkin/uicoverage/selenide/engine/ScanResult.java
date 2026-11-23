package ru.negorkin.uicoverage.selenide.engine;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Result of {@link SelectorEngine#scan}.
 *
 * @param elements   matched elements in document order
 * @param containers all modal-like containers in the document (open and closed)
 * @param locators   per requested PageObject locator id: how it matched
 * @param url        {@code location.href} at scan time (null if unknown)
 * @param shared     groups of locator ids that point to the same node
 */
public record ScanResult(List<ElementInfo> elements,
                         List<ContainerInfo> containers,
                         Map<String, LocatorMatch> locators,
                         String url,
                         List<List<String>> shared) {

    static final ScanResult EMPTY = new ScanResult(List.of(), List.of(), Map.of(), null, List.of());

    static ScanResult from(Object raw) {
        if (!(raw instanceof Map<?, ?> m)) return EMPTY;
        List<ElementInfo> elements = JsValues.list(m.get("elements")).stream()
                .map(ElementInfo::from).filter(Objects::nonNull).toList();
        List<ContainerInfo> containers = JsValues.list(m.get("containers")).stream()
                .map(ContainerInfo::from).filter(Objects::nonNull).toList();
        Object url = m.get("url");
        List<List<String>> shared = JsValues.list(m.get("shared")).stream().map(JsValues::strings).toList();
        return new ScanResult(elements, containers, locatorMatches(m.get("locators")), url == null ? null : url.toString(),
                shared);
    }

    static Map<String, LocatorMatch> locatorMatches(Object raw) {
        Map<String, LocatorMatch> out = new LinkedHashMap<>();
        if (raw instanceof Map<?, ?> lm) {
            lm.forEach((k, v) -> out.put(k.toString(), LocatorMatch.from(v)));
        }
        return out;
    }
}
