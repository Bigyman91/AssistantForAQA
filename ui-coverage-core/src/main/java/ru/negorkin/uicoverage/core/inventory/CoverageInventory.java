package ru.negorkin.uicoverage.core.inventory;

import ru.negorkin.uicoverage.core.model.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Central thread-safe store for all discovered elements and their coverage state.
 *
 * <p>Both the PageObject scanner and the DOM scanner call {@link #merge} to register
 * elements. The WebDriver listener calls {@link #markTouched} on each interaction.</p>
 */
public class CoverageInventory {

    private final ConcurrentHashMap<ElementKey, CoverageEntry> entries = new ConcurrentHashMap<>();
    private final Set<PageKey> visitedPages = ConcurrentHashMap.newKeySet();
    /** Page → screenshot taken when the page was first scanned. */
    private final ConcurrentHashMap<PageKey, PageScreenshot> screenshots = new ConcurrentHashMap<>();
    /** Page → groups of PageObject fields (declaredIn) that locate the same node. */
    private final ConcurrentHashMap<PageKey, Set<List<String>>> duplicates = new ConcurrentHashMap<>();
    /** Page → tests that opened it. */
    private final ConcurrentHashMap<PageKey, Set<String>> pageTests = new ConcurrentHashMap<>();

    // ── page visits ───────────────────────────────────────────────────────────

    /** Mark a page as visited by at least one test. */
    public void markPageVisited(PageKey page) {
        if (page == null) return;
        visitedPages.add(page);
        String test = CoverageRecorder.currentTestOrNull();
        if (test != null) markPageVisitedBy(page, test);
    }

    /** Record that {@code testId} opened {@code page} (also used when merging snapshots). */
    public void markPageVisitedBy(PageKey page, String testId) {
        visitedPages.add(page);
        pageTests.computeIfAbsent(page, p -> ConcurrentHashMap.newKeySet()).add(testId);
    }

    /** Tests that opened {@code page}, sorted. */
    public List<String> testsOfPage(PageKey page) {
        Set<String> t = pageTests.get(page);
        return t == null ? List.of() : t.stream().sorted().toList();
    }

    /** Several PageObject fields ({@code declaredIn}, sorted) locate the same node on {@code page}. */
    public void recordDuplicate(PageKey page, List<String> fields) {
        if (page == null || fields == null || fields.size() < 2) return;
        duplicates.computeIfAbsent(page, p -> ConcurrentHashMap.newKeySet()).add(List.copyOf(fields));
    }

    public Map<PageKey, Set<List<String>>> duplicates() {
        Map<PageKey, Set<List<String>>> out = new HashMap<>();
        duplicates.forEach((p, g) -> out.put(p, Set.copyOf(g)));
        return out;
    }

    public void setScreenshot(PageKey page, PageScreenshot shot) {
        if (page != null && shot != null) screenshots.putIfAbsent(page, shot);
    }

    public Optional<PageScreenshot> screenshot(PageKey page) {
        return Optional.ofNullable(screenshots.get(page));
    }

    public boolean hasScreenshot(PageKey page) {
        return screenshots.containsKey(page);
    }

    public Map<PageKey, PageScreenshot> screenshots() {
        return Map.copyOf(screenshots);
    }

    /** Pages that were actually opened during the run. */
    public Set<PageKey> visitedPages() {
        return Set.copyOf(visitedPages);
    }

    // ── write ─────────────────────────────────────────────────────────────────

    /**
     * Register or enrich an element from {@code element} with the given {@code origin}.
     * Safe for concurrent calls.
     */
    public void merge(DiscoveredElement element, Origin origin) {
        ElementKey key = element.toElementKey();
        entries.compute(key, (k, existing) -> {
            CoverageEntry entry = existing != null
                    ? existing
                    : new CoverageEntry(k, element.getDisplayName());
            entry.addOrigin(origin);
            entry.refineDisplayName(element.getDisplayName());
            if (element.getDeclaredIn() != null) {
                entry.setDeclaredIn(element.getDeclaredIn());
            }
            if ("dynamic".equals(element.getSelectorResolution())) {
                entry.setSelectorResolution("dynamic");
            }
            entry.setExpectedStates(element.getExpectedStates());
            entry.setSuggestedTestId(element.getSuggestedTestId());
            if (element.getDeclaredAt() != null) {
                entry.setDeclaredAt(element.getDeclaredAt());
            }
            if (element.getLocator() != null) {
                entry.setLocator(element.getLocator().display());
                entry.setCollection(element.getLocator().isCollection());
            }
            return entry;
        });
    }

    /**
     * Record a test interaction with the element identified by {@code key}.
     * If the key is not in the inventory yet (ghost), creates an entry with {@link Origin#INTERACTION}.
     */
    public void markTouched(ElementKey key, InteractionType type) {
        entries.compute(key, (k, existing) -> {
            CoverageEntry entry = existing != null
                    ? existing
                    : new CoverageEntry(k, k.getSelector().getValue());
            entry.addOrigin(Origin.INTERACTION);
            entry.markTouched(type, CoverageRecorder.currentTestOrNull());
            return entry;
        });
    }

    /** The entry for {@code key}, created without origins if absent (used when restoring snapshots). */
    public CoverageEntry entry(ElementKey key, String displayName) {
        return entries.computeIfAbsent(key, k -> new CoverageEntry(k, displayName));
    }

    // ── read ──────────────────────────────────────────────────────────────────

    public Optional<CoverageEntry> get(ElementKey key) {
        return Optional.ofNullable(entries.get(key));
    }

    public List<CoverageEntry> allEntries() {
        return List.copyOf(entries.values());
    }

    public Set<PageKey> pages() {
        return entries.keySet().stream()
                .map(k -> k.getPageKey())
                .collect(Collectors.toUnmodifiableSet());
    }

    public List<CoverageEntry> entriesForPage(PageKey page) {
        return entries.values().stream()
                .filter(e -> e.getKey().getPageKey().equals(page))
                .collect(Collectors.toUnmodifiableList());
    }

    public int size() {
        return entries.size();
    }

    public void clear() {
        entries.clear();
        visitedPages.clear();
        pageTests.clear();
        screenshots.clear();
        duplicates.clear();
    }
}
