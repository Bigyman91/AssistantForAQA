package ru.negorkin.uicoverage.selenide.engine;

import java.util.Map;

/**
 * A grouping element around controls: modal, form, tab, nav, header, footer, aside, section.
 *
 * @param type    modal | form | tab | nav | header | footer | aside | section
 * @param title   heading / aria-label text, empty if none
 * @param css     anchor CSS, null if the container has no stable attribute
 * @param xpath   anchor XPath (may be heading-based), null if no anchor
 * @param visible whether the container is currently rendered
 */
public record ContainerInfo(String type, String title, String css, String xpath, boolean visible) {

    public boolean isModal() {
        return "modal".equals(type);
    }

    static ContainerInfo from(Object raw) {
        if (!(raw instanceof Map<?, ?> m)) return null;
        Object css = m.get("css");
        Object xpath = m.get("xpath");
        return new ContainerInfo(
                JsValues.str(m.get("type")),
                JsValues.str(m.get("title")),
                css == null ? null : css.toString(),
                xpath == null ? null : xpath.toString(),
                JsValues.bool(m.get("visible")));
    }
}
