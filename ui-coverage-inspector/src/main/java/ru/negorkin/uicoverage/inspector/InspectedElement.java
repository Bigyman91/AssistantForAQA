package ru.negorkin.uicoverage.inspector;

import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;
import ru.negorkin.uicoverage.selenide.engine.ElementStructure;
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
 * @param structure   record / block / data-testid candidate (see {@link ElementStructure}); null — unique as is
 */
public record InspectedElement(Map<String, String> attributes,
                               ContainerInfo container,
                               Locator css,
                               Locator xpath,
                               List<String> shadowHosts,
                               boolean visible,
                               String source,
                               List<String> coveredBy,
                               ElementStructure structure) {

    public static final String SCAN = "scan";
    public static final String OBSERVED = "observed";
    /** Engine-side bookkeeping: URL the observed element appeared on (not part of the output). */
    static final String PAGE_URL = "pageUrl";

    public InspectedElement(Map<String, String> attributes, ContainerInfo container, Locator css, Locator xpath,
                            List<String> shadowHosts, boolean visible, String source, List<String> coveredBy) {
        this(attributes, container, css, xpath, shadowHosts, visible, source, coveredBy, null);
    }

    public InspectedElement {
        attributes  = Map.copyOf(attributes);
        shadowHosts = List.copyOf(shadowHosts);
        coveredBy   = List.copyOf(coveredBy);
    }

    static InspectedElement of(ElementInfo info, String source, List<String> coveredBy) {
        var sel = info.selectors();
        Map<String, String> attributes = new java.util.LinkedHashMap<>(info.attributes());
        attributes.remove(PAGE_URL);
        return new InspectedElement(attributes, info.container(),
                sel != null ? sel.css() : null, sel != null ? sel.xpath() : null,
                sel != null ? sel.shadowHosts() : List.of(),
                info.visible(), source, coveredBy, info.structure());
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

    /**
     * Human-readable label: visible text, aria-label, label, placeholder, title, test id, name, id, tag —
     * skipping values that are data (a username, a count, an id): they would name the field after test data.
     */
    public String label() {
        for (String k : List.of("text", "ariaLabel", "labelText", "placeholder", "title", "testid", "name", "id")) {
            String v = attr(k);
            if (!v.isBlank() && !(k.equals("text") && hasOptionText()) && !looksLikeData(v)) return v;
        }
        return tag();
    }

    private static final java.util.regex.Pattern DATA_TOKEN = java.util.regex.Pattern.compile(
            "(?i)(^|[^a-z0-9_-])(?=[a-z0-9_-]*\\d)(?=[a-z0-9_-]*[a-z])[a-z0-9_-]{8,}($|[^a-z0-9_-])"
                    + "|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** Same rule as the engine's: generated ids / usernames (letters+digits, 8+), uuids, plain numbers. */
    public static boolean looksLikeData(String s) {
        String t = s == null ? "" : s.trim();
        return ElementKeyResolver.isGeneratedId(t) || t.matches("[\\d\\s.,:/()+%-]+") || DATA_TOKEN.matcher(t).find();
    }

    /** A {@code <select>}'s text is the concatenation of its options — not a name. */
    public boolean hasOptionText() {
        return tag().equals("select") || tag().equals("datalist");
    }

    /** Identity across captures of the same page. */
    public String key() {
        if (structure != null && structure.inRecord()) {   // every record of a list is one element
            return "r:" + (structure.block() != null ? structure.block().xpath() : "") + "|" + structure.row()
                    + "|" + structure.inner().xpath();
        }
        if (xpath != null) return "x:" + xpath.value();
        return "c:" + String.join(" >>> ", shadowHosts) + " >>> " + (css != null ? css.value() : attr("cssPath"));
    }

    /**
     * This element located without its content — when the content turned out to be data: the alternative
     * structure, or for a plain alternative the content-free locator itself.
     */
    public InspectedElement withoutContent() {
        ElementStructure alt = structure == null ? null : structure.alt();
        if (alt == null) return this;
        // the text was data (one visit's author, count…): neither locate nor name the element by it
        Map<String, String> attrs = new java.util.LinkedHashMap<>(attributes);
        attrs.remove("text");
        attrs.remove("title");
        if (alt.plain() && alt.inner() != null) {
            Locator x = new Locator(alt.inner().xpath(), alt.inner().strategy(), false, false);
            return new InspectedElement(attrs, container, null, x, shadowHosts, visible, source, coveredBy, null);
        }
        return new InspectedElement(attrs, container, css, xpath, shadowHosts, visible, source, coveredBy, alt);
    }

    /** Combine two captures of the same element. */
    InspectedElement merge(InspectedElement other) {
        Set<String> covered = new LinkedHashSet<>(coveredBy);
        covered.addAll(other.coveredBy);
        return new InspectedElement(attributes, container != null ? container : other.container,
                css, xpath, shadowHosts,
                visible || other.visible,
                SCAN.equals(source) || SCAN.equals(other.source) ? SCAN : OBSERVED,
                new ArrayList<>(covered), structure != null ? structure : other.structure);
    }
}
