package ru.negorkin.uicoverage.selenide.engine;

import java.util.List;
import java.util.Objects;

/**
 * Result of {@link SelectorEngine#scan}.
 *
 * @param elements   matched elements in document order
 * @param containers all modal-like containers in the document (open and closed)
 */
public record ScanResult(List<ElementInfo> elements, List<ContainerInfo> containers) {

    static final ScanResult EMPTY = new ScanResult(List.of(), List.of());

    static ScanResult from(Object raw) {
        if (!(raw instanceof java.util.Map<?, ?> m)) return EMPTY;
        List<ElementInfo> elements = JsValues.list(m.get("elements")).stream()
                .map(ElementInfo::from).filter(Objects::nonNull).toList();
        List<ContainerInfo> containers = JsValues.list(m.get("containers")).stream()
                .map(ContainerInfo::from).filter(Objects::nonNull).toList();
        return new ScanResult(elements, containers);
    }
}
