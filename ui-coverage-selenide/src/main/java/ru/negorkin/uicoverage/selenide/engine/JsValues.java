package ru.negorkin.uicoverage.selenide.engine;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Conversions for values returned by {@code JavascriptExecutor.executeScript}. */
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

    /** Only the string-valued entries of a JS object, e.g. for ElementKeyResolver. */
    static Map<String, String> stringEntries(Map<?, ?> m) {
        Map<String, String> out = new LinkedHashMap<>();
        m.forEach((k, v) -> {
            if (v instanceof String s) out.put(k.toString(), s);
        });
        return out;
    }
}
