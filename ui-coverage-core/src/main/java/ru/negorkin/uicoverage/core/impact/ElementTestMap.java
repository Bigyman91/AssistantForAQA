package ru.negorkin.uicoverage.core.impact;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import ru.negorkin.uicoverage.core.report.CoverageReport;
import ru.negorkin.uicoverage.core.report.ElementCoverage;
import ru.negorkin.uicoverage.core.report.PageCoverage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * {@code element-test-map.json}: which tests touch which PageObject fields — the basis for running
 * only the tests affected by a change ({@link ImpactedTests}).
 *
 * @param elements PageObject fields touched by at least one test
 */
public record ElementTestMap(List<Element> elements) {

    public static final String FILE = "element-test-map.json";

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * @param declaredIn {@code OrderPage#submit}
     * @param declaredAt {@code src/test/java/.../OrderPage.java:42}, null for fields read via reflection
     */
    public record Element(String page, String element, String declaredIn, String declaredAt,
                          String locator, List<String> tests) {}

    public ElementTestMap {
        elements = List.copyOf(elements);
    }

    public static ElementTestMap of(CoverageReport report) {
        List<Element> out = new ArrayList<>();
        for (PageCoverage page : report.getPages()) {
            for (ElementCoverage e : page.getElements()) {
                if (e.getDeclaredIn() == null || e.getTests().isEmpty()) continue;
                out.add(new Element(page.getPageKey(), e.getDisplayName(), e.getDeclaredIn(), e.getDeclaredAt(),
                        e.getLocator() != null ? e.getLocator() : e.getSelectorCanonical(),
                        new ArrayList<>(e.getTests().keySet())));
            }
        }
        out.sort(Comparator.comparing(Element::declaredIn).thenComparing(Element::page));
        return new ElementTestMap(out);
    }

    public Path write(Path dir) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(FILE);
            JSON.writeValue(file.toFile(), this);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + FILE, e);
        }
    }

    public static ElementTestMap read(Path file) {
        try {
            return JSON.readValue(file.toFile(), ElementTestMap.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    /**
     * Tests touching fields declared in any of the changed files. A file matches a field when the
     * field's source path ends with it (or vice versa), or — for fields without a known source — when
     * the file name equals the declaring class ({@code OrderPage.java} ↔ {@code OrderPage#…}).
     */
    public SortedSet<String> impacted(Collection<String> changedFiles) {
        SortedSet<String> tests = new TreeSet<>();
        for (String raw : changedFiles) {
            String changed = raw.replace('\\', '/');
            String fileName = changed.substring(changed.lastIndexOf('/') + 1);
            String className = fileName.endsWith(".java") ? fileName.substring(0, fileName.length() - 5) : fileName;
            for (Element e : elements) {
                if (matches(e, changed, className)) tests.addAll(e.tests());
            }
        }
        return tests;
    }

    private static boolean matches(Element e, String changed, String className) {
        if (e.declaredAt() != null) {
            String source = e.declaredAt().replace('\\', '/');
            int colon = source.lastIndexOf(':');
            if (colon > 0) source = source.substring(0, colon);
            if (source.endsWith(changed) || changed.endsWith(source)) return true;
        }
        return e.declaredIn() != null && e.declaredIn().startsWith(className + "#");
    }
}
