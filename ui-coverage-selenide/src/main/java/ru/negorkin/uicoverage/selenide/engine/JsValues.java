package ru.negorkin.uicoverage.selenide.engine;

import ru.negorkin.uicoverage.core.model.PoLocator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Conversions to and from values passed through {@code JavascriptExecutor.executeScript}. */
final class JsValues {

    private JsValues() {}

    static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    static boolean bool(Object o) {
        return o instanceof Boolean b && b;
    }

    static int integer(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    static List<?> list(Object o) {
        return o instanceof List<?> l ? l : List.of();
    }

    static List<String> strings(Object o) {
        return list(o).stream().map(JsValues::str).toList();
    }

    /** Only the string-valued entries of a JS object, e.g. for ElementKeyResolver. */
    static Map<String, String> stringEntries(Map<?, ?> m) {
        Map<String, String> out = new LinkedHashMap<>();
        m.forEach((k, v) -> {
            if (v instanceof String s) out.put(k.toString(), s);
        });
        return out;
    }

    /** {@code [{id, steps: [{kind, value, firstOnly}]}]} as expected by the engine. */
    static List<Map<String, Object>> locators(Map<String, PoLocator> locators) {
        List<Map<String, Object>> out = new ArrayList<>();
        locators.forEach((id, loc) -> {
            List<Map<String, Object>> steps = new ArrayList<>();
            for (PoLocator.Step s : loc.steps()) {
                steps.add(Map.of("kind", s.kind().name(), "value", s.value(), "firstOnly", s.firstOnly()));
            }
            out.add(Map.of("id", id, "steps", steps));
        });
        return out;
    }
}
