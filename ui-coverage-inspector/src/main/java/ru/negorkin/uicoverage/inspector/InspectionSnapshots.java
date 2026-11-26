package ru.negorkin.uicoverage.inspector;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.stream.Stream;

/**
 * Inspection of forked test JVMs (same {@code ui-coverage.run-id}): every fork saves what it saw to
 * {@code <inspector-dir>/raw/<pid>-<uuid>.json}, then merges all snapshots of the run so far and writes
 * the combined output under a file lock — the last fork to finish leaves the complete result.
 */
public final class InspectionSnapshots {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(InspectionSnapshots.class);

    public static final String RAW_DIR = "raw";
    private static final String LOCK = ".lock";
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    record Snapshot(String runId, long pid, List<PageSnapshot> pages) {}

    record PageSnapshot(String pageKey, List<String> urls, List<InspectedElement> elements,
                        List<ContainerInfo> modals, Map<String, String> poFields, Set<String> poFound,
                        String classNameHint) {}

    private InspectionSnapshots() {}

    /** Saves this JVM's pages as a snapshot of {@code runId}. */
    public static Path save(List<PageInspection> pages, String runId, Path outDir) throws IOException {
        Path raw = outDir.resolve(RAW_DIR);
        Files.createDirectories(raw);
        long pid = ProcessHandle.current().pid();
        Path file = raw.resolve(pid + "-" + UUID.randomUUID() + ".json");
        List<PageSnapshot> list = pages.stream().map(InspectionSnapshots::toSnapshot).toList();
        Path tmp = raw.resolve(file.getFileName() + ".tmp");
        JSON.writeValue(tmp.toFile(), new Snapshot(runId, pid, list));
        Files.move(tmp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE);   // readers never see half a file
        return file;
    }

    /** All pages seen by the forks of {@code runId} so far, merged per URL template. */
    public static List<PageInspection> merge(Path outDir, String runId) throws IOException {
        Path raw = outDir.resolve(RAW_DIR);
        Map<PageKey, PageInspection> merged = new TreeMap<>(Comparator.comparing(PageKey::getTemplate));
        if (!Files.isDirectory(raw)) return List.of();
        try (Stream<Path> files = Files.list(raw)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                Snapshot s;
                try {
                    s = JSON.readValue(f.toFile(), Snapshot.class);
                } catch (IOException e) {
                    LOG.warn("[UiCoverage] Inspector snapshot {} is not readable, skipped: {}", f.getFileName(), e.getMessage());
                    continue;
                }
                if (!Objects.equals(s.runId(), runId)) continue;
                for (PageSnapshot p : s.pages()) {
                    PageKey key = new PageKey(p.pageKey());
                    absorb(merged.computeIfAbsent(key, PageInspection::new), p);
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    /** Runs {@code action} while holding an exclusive lock on {@code outDir} (across JVMs). */
    public static void locked(Path outDir, IoAction action) throws IOException {
        Files.createDirectories(outDir);
        try (FileChannel ch = FileChannel.open(outDir.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = ch.lock()) {
            action.run();
        }
    }

    @FunctionalInterface
    public interface IoAction {
        void run() throws IOException;
    }

    private static PageSnapshot toSnapshot(PageInspection p) {
        return new PageSnapshot(p.pageKey().getTemplate(), p.urls(), p.elements(), p.modals(),
                p.poFields(), p.poFound(), p.classNameHint());
    }

    private static void absorb(PageInspection page, PageSnapshot s) {
        s.urls().forEach(page::addUrl);
        s.elements().forEach(page::add);
        s.modals().forEach(page::addModal);
        s.poFields().forEach((field, locator) -> page.pageObjectField(field, locator, s.poFound().contains(field)));
        page.classNameHint(s.classNameHint());
    }
}
