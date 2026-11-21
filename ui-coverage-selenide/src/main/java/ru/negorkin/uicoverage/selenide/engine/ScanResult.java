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
 */
public record ScanResult(List<ElementInfo> elements,
                         List<ContainerInfo> containers,
                         Map<String, LocatorMatch> locators,
                         String url) {

    static final ScanResult EMPTY = new ScanResult(List.of(), List.of(), Map.of(), null);

    static ScanResult from(Object raw) {
        if (!(raw instanceof Map<?, ?> m)) return EMPTY;
        List<ElementInfo> elements = JsValues.list(m.get("elements")).stream()
                .map(ElementInfo::from).filter(Objects::nonNull).toList();
        List<ContainerInfo> containers = JsValues.list(m.get("containers")).stream()
                .map(ContainerInfo::from).filter(Objects::nonNull).toList();
        Object url = m.get("url");
        return new ScanResult(elements, containers, locatorMatches(m.get("locators")), url == null ? null : url.toString());
    }

    static Map<String, LocatorMatch> locatorMatches(Object raw) {
        Map<String, LocatorMatch> out = new LinkedHashMap<>();
        if (raw instanceof Map<?, ?> lm) {
            lm.forEach((k, v) -> out.put(k.toString(), LocatorMatch.from(v)));
        }
        return out;
    }
}
