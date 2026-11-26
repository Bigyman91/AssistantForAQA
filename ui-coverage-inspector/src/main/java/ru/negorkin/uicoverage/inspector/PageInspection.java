package ru.negorkin.uicoverage.inspector;

import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;

import java.util.*;

/**
 * Everything the inspector learned about one page (URL template) over all captures.
 * Thread-safe: captures from parallel tests may hit the same page.
 */
public final class PageInspection {

    private final PageKey pageKey;
    private final Set<String> urls = new LinkedHashSet<>();
    private final Map<String, InspectedElement> elements = new LinkedHashMap<>();
    private final Map<String, ContainerInfo> modals = new LinkedHashMap<>();
    /** Existing PageObject fields for this page: declaredIn → locator, and which were ever found. */
    private final Map<String, String> poFields = new LinkedHashMap<>();
    private final Set<String> poFound = new HashSet<>();
    private volatile String classNameHint;

    PageInspection(PageKey pageKey) {
        this.pageKey = pageKey;
    }

    public PageKey pageKey() {
        return pageKey;
    }

    public synchronized List<String> urls() {
        return List.copyOf(urls);
    }

    public synchronized List<InspectedElement> elements() {
        return List.copyOf(elements.values());
    }

    public synchronized List<ContainerInfo> modals() {
        return List.copyOf(modals.values());
    }

    /** Preferred PageObject class name (e.g. from {@code UiInspector.dump("orders")}); may be null. */
    public String classNameHint() {
        return classNameHint;
    }

    void classNameHint(String hint) {
        if (hint != null && !hint.isBlank()) this.classNameHint = hint;
    }

    // ── comparison with existing PageObjects ─────────────────────────────────

    /** Elements on the page that no existing PageObject field locates — candidates to add. */
    public synchronized List<InspectedElement> undeclaredElements() {
        return elements.values().stream().filter(e -> !e.isDeclared()).toList();
    }

    /** Existing PageObject fields ({@code declaredIn → locator}) never found on the page. */
    public synchronized Map<String, String> missingFields() {
        Map<String, String> out = new LinkedHashMap<>();
        poFields.forEach((field, locator) -> {
            if (!poFound.contains(field)) out.put(field, locator);
        });
        return out;
    }

    synchronized Map<String, String> poFields() {
        return new LinkedHashMap<>(poFields);
    }

    synchronized Set<String> poFound() {
        return new HashSet<>(poFound);
    }

    public synchronized boolean hasPageObjects() {
        return !poFields.isEmpty();
    }

    // ── mutation (UiInspector) ────────────────────────────────────────────────

    synchronized void addUrl(String url) {
        if (url != null) urls.add(url);
    }

    synchronized void add(InspectedElement e) {
        if (e.css() == null && e.xpath() == null) return;
        elements.merge(e.key(), e, InspectedElement::merge);
        if (e.inModal()) {
            ContainerInfo c = e.container();
            modals.putIfAbsent(modalKey(c), c);
        }
    }

    synchronized void addModal(ContainerInfo c) {
        modals.putIfAbsent(modalKey(c), c);
    }

    synchronized void pageObjectField(String declaredIn, String locator, boolean found) {
        poFields.putIfAbsent(declaredIn, locator);
        if (found) poFound.add(declaredIn);
    }

    static String modalKey(ContainerInfo c) {
        if (!c.title().isBlank()) return "t:" + c.title();
        if (c.xpath() != null) return "x:" + c.xpath();
        return "c:" + c.css();
    }
}
