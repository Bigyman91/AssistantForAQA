package ru.negorkin.uicoverage.core.merge;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Raw snapshots of forked runs: write one per JVM, read and merge all of a run.
 *
 * <p>Merge rules per entry: origins union, touch counts add up, deepest interaction wins, PageObject
 * metadata (declaredIn, locator) taken from whichever snapshot has it. Visited pages: union.</p>
 */
public final class Snapshots {

    public static final String RAW_DIR = "raw";

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private Snapshots() {}

    // ── capture ──────────────────────────────────────────────────────────────

    public static InventorySnapshot of(CoverageInventory inventory, String runId, int knownPagesTotal,
                                       double thresholdPages, double thresholdElements, boolean failOnThreshold) {
        return of(inventory, runId, knownPagesTotal, thresholdPages, thresholdElements, failOnThreshold, List.of());
    }

    public static InventorySnapshot of(CoverageInventory inventory, String runId, int knownPagesTotal,
                                       double thresholdPages, double thresholdElements, boolean failOnThreshold,
                                       List<String> unmappedPageObjects) {
        return of(inventory, runId, knownPagesTotal, thresholdPages, thresholdElements, failOnThreshold,
                unmappedPageObjects, false, null, List.of(), List.of(), "", List.of());
    }

    public static InventorySnapshot of(CoverageInventory inventory, String runId, int knownPagesTotal,
                                       double thresholdPages, double thresholdElements, boolean failOnThreshold,
                                       List<String> unmappedPageObjects, boolean noRegression, String baselineReport,
                                       List<String> knownPages, List<String> analyticsFiles, String baseUrl,
                                       List<String> urlPatterns) {
        List<InventorySnapshot.Entry> entries = inventory.allEntries().stream().map(Snapshots::entry).toList();
        List<String> visited = inventory.visitedPages().stream().map(PageKey::getTemplate).sorted().toList();
        Map<String, List<String>> pageTests = new TreeMap<>();
        for (PageKey p : inventory.visitedPages()) {
            List<String> t = inventory.testsOfPage(p);
            if (!t.isEmpty()) pageTests.put(p.getTemplate(), t);
        }
        return new InventorySnapshot(runId == null ? "" : runId, ProcessHandle.current().pid(), Instant.now().toString(),
                knownPagesTotal, thresholdPages, thresholdElements, failOnThreshold, visited, entries,
                unmappedPageObjects, pageTests,
                inventory.screenshots().entrySet().stream()
                        .collect(Collectors.toMap(x -> x.getKey().getTemplate(), Map.Entry::getValue)),
                noRegression, baselineReport, knownPages,
                inventory.duplicates().entrySet().stream().collect(Collectors.toMap(
                        x -> x.getKey().getTemplate(), x -> List.copyOf(x.getValue()))),
                analyticsFiles, baseUrl, urlPatterns);
    }

    private static InventorySnapshot.Entry entry(CoverageEntry e) {
        Selector s = e.getKey().getSelector();
        return new InventorySnapshot.Entry(
                e.getKey().getPageKey().getTemplate(), s.getValue(), s.getType().name(), s.getCanonical(),
                e.getDisplayName(),
                e.getOrigins().stream().map(Origin::name).collect(Collectors.toCollection(TreeSet::new)),
                e.getInteractionCount(),
                e.getMaxInteraction() == null ? null : e.getMaxInteraction().name(),
                e.getLastTouched() == null ? null : e.getLastTouched().toString(),
                e.getDeclaredIn(), e.getSelectorResolution(), e.getLocator(), e.isCollection(),
                e.getDeclaredAt(),
                e.getTests().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, x -> x.getValue().name())),
                e.getSuggestedCss(), e.getSuggestedXpath(),
                e.getRect(), e.getCollectionSize(), e.isCollection() ? e.getTouchedItems() : 0,
                e.getObservedStates().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, x -> x.getValue().name())),
                e.getExpectedStates(), e.getSuggestedTestId());
    }

    // ── files ────────────────────────────────────────────────────────────────

    public static void write(InventorySnapshot snapshot, Path file) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            JSON.writeValue(tmp.toFile(), snapshot);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write coverage snapshot " + file, e);
        }
    }

    /** All snapshots in {@code rawDir}; with a non-blank {@code runId}, only that run's. */
    public static List<InventorySnapshot> readAll(Path rawDir, String runId) {
        if (!Files.isDirectory(rawDir)) return List.of();
        List<InventorySnapshot> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(rawDir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                InventorySnapshot s = JSON.readValue(f.toFile(), InventorySnapshot.class);
                if (runId == null || runId.isBlank() || runId.equals(s.runId())) out.add(s);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read coverage snapshots from " + rawDir, e);
        }
        return out;
    }

    /**
     * Run {@code action} holding an exclusive lock on {@code rawDir/.lock} — serialises
     * write-merge-report across forked JVMs finishing at the same time.
     */
    public static <T> T withLock(Path rawDir, Supplier<T> action) {
        try {
            Files.createDirectories(rawDir);
            try (FileChannel ch = FileChannel.open(rawDir.resolve(".lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock ignored = ch.lock()) {
                return action.get();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot lock " + rawDir, e);
        }
    }

    // ── merge ────────────────────────────────────────────────────────────────

    /** Union of the unmapped PageObject classes reported by the snapshots. */
    public static List<String> unmapped(List<InventorySnapshot> snapshots) {
        return snapshots.stream().flatMap(s -> s.unmappedPageObjects().stream()).distinct().sorted().toList();
    }

    public static CoverageInventory merge(List<InventorySnapshot> snapshots) {
        CoverageInventory inventory = new CoverageInventory();
        for (InventorySnapshot s : snapshots) {
            s.visitedPages().forEach(p -> inventory.markPageVisited(new PageKey(p)));
            s.pageTests().forEach((p, tests) -> tests.forEach(t -> inventory.markPageVisitedBy(new PageKey(p), t)));
            s.screenshots().forEach((p, shot) -> inventory.setScreenshot(new PageKey(p), shot));
            s.duplicates().forEach((p, groups) -> groups.forEach(g -> inventory.recordDuplicate(new PageKey(p), g)));
            for (InventorySnapshot.Entry e : s.entries()) restore(inventory, e);
        }
        return inventory;
    }

    private static void restore(CoverageInventory inventory, InventorySnapshot.Entry e) {
        PageKey page = new PageKey(e.page());
        Selector selector = Selector.restore(e.selectorValue(), SelectorType.valueOf(e.selectorType()), e.selectorCanonical());
        for (String origin : e.origins()) {
            Origin o = Origin.valueOf(origin);
            if (o == Origin.INTERACTION) continue;          // re-created by absorbTouches below
            inventory.merge(DiscoveredElement.builder(page, selector, o)
                    .displayName(e.displayName())
                    .declaredIn(e.declaredIn())
                    .selectorResolution(e.selectorResolution())
                    .build(), o);
        }
        CoverageEntry entry = inventory.entry(new ElementKey(page, selector), e.displayName());
        if (e.declaredAt() != null) entry.setDeclaredAt(e.declaredAt());
        if (e.rect() != null && entry.getRect() == null) entry.setRect(e.rect());
        entry.updateCollectionSize(e.collectionSize());
        entry.setExpectedStates(e.expectedStates());
        entry.setSuggestedTestId(e.suggestedTestId());
        e.observedStates().forEach((state, level) -> entry.recordStates(List.of(state), InteractionType.valueOf(level)));
        entry.addTouchedItems(e.touchedItems());
        if (e.suggestedCss() != null || e.suggestedXpath() != null) {
            entry.setSuggestion(e.suggestedCss(), e.suggestedXpath());
        }
        e.tests().forEach((test, level) -> entry.recordTest(test, InteractionType.valueOf(level)));
        if (e.locator() != null) {
            entry.setLocator(e.locator());
            entry.setCollection(e.collection());
        }
        if (e.origins().contains(Origin.INTERACTION.name())) entry.addOrigin(Origin.INTERACTION);
        if (e.maxInteraction() != null || e.interactionCount() > 0) {
            entry.absorbTouches(e.interactionCount(),
                    e.maxInteraction() == null ? null : InteractionType.valueOf(e.maxInteraction()),
                    e.lastTouched() == null ? null : Instant.parse(e.lastTouched()));
        }
    }
}
