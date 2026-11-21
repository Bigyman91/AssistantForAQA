package ru.negorkin.uicoverage.inspector;

import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;
import ru.negorkin.uicoverage.selenide.engine.ElementInfo;
import ru.negorkin.uicoverage.selenide.engine.Locator;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One element found by the inspector, with its best selectors.
 *
 * @param attributes  raw attributes from the engine (tag, testid, id, name, ariaLabel, text, labelText...)
 * @param container   nearest container (modal, form...), or null
 * @param css         best CSS (never null)
 * @param xpath       best XPath (null inside Shadow DOM)
 * @param shadowHosts CSS paths of shadow hosts, outermost first
 * @param visible     rendered at least once when captured
 * @param source      {@code scan} (full-page scan) or {@code observed} (appeared between actions)
 * @param coveredBy   existing PageObject fields locating this element ({@code OrderPage#submit})
 */
public record InspectedElement(Map<String, String> attributes,
                               ContainerInfo container,
                               Locator css,
                               Locator xpath,
                               List<String> shadowHosts,
                               boolean visible,
                               String source,
                               List<String> coveredBy) {

    public static final String SCAN = "scan";
    public static final String OBSERVED = "observed";

    public InspectedElement {
        attributes  = Map.copyOf(attributes);
        shadowHosts = List.copyOf(shadowHosts);
        coveredBy   = List.copyOf(coveredBy);
    }

    static InspectedElement of(ElementInfo info, String source, List<String> coveredBy) {
        var sel = info.selectors();
        return new InspectedElement(info.attributes(), info.container(),
                sel != null ? sel.css() : null, sel != null ? sel.xpath() : null,
                sel != null ? sel.shadowHosts() : List.of(),
                info.visible(), source, coveredBy);
    }

    public String attr(String name) {
        return attributes.getOrDefault(name, "");
    }

    public String tag() {
        return attr("tag");
    }

    public boolean inShadow() {
        return !shadowHosts.isEmpty();
    }

    public boolean inModal() {
        return container != null && container.isModal();
    }

    public boolean isDeclared() {
        return !coveredBy.isEmpty();
    }

    /** Human-readable label: visible text, aria-label, label, placeholder, title, test id, name, id, tag. */
    public String label() {
        for (String k : List.of("text", "ariaLabel", "labelText", "placeholder", "title", "testid", "name", "id")) {
            String v = attr(k);
            if (!v.isBlank() && !(k.equals("text") && hasOptionText())) return v;
        }
        return tag();
    }

    /** A {@code <select>}'s text is the concatenation of its options — not a name. */
    public boolean hasOptionText() {
        return tag().equals("select") || tag().equals("datalist");
    }

    /** Identity across captures of the same page. */
    String key() {
        if (xpath != null) return "x:" + xpath.value();
        return "c:" + String.join(" >>> ", shadowHosts) + " >>> " + (css != null ? css.value() : attr("cssPath"));
    }

    /** Combine two captures of the same element. */
    InspectedElement merge(InspectedElement other) {
        Set<String> covered = new LinkedHashSet<>(coveredBy);
        covered.addAll(other.coveredBy);
        return new InspectedElement(attributes, container != null ? container : other.container,
                css, xpath, shadowHosts,
                visible || other.visible,
                SCAN.equals(source) || SCAN.equals(other.source) ? SCAN : OBSERVED,
                new ArrayList<>(covered));
    }
}
