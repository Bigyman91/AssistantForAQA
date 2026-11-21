package ru.negorkin.uicoverage.core.report;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

/**
 * Writes a {@link CoverageReport} as a self-contained HTML file.
 *
 * <p>The template {@code report-template.html} lives in
 * {@code ui-coverage-core/src/main/resources/} and contains placeholder
 * tokens replaced at write time.</p>
 */
public class HtmlReportWriter {

    private final Path outputDir;

    public HtmlReportWriter(Path outputDir) {
        this.outputDir = outputDir;
    }

    public Path write(CoverageReport report) {
        try {
            Files.createDirectories(outputDir);
            String template = loadTemplate();
            String html = render(template, report);
            Path file = outputDir.resolve("report.html");
            Files.writeString(file, html, StandardCharsets.UTF_8);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write HTML coverage report", e);
        }
    }

    // ── rendering ─────────────────────────────────────────────────────────────

    private String render(String template, CoverageReport r) {
        CoverageReport.Summary s = r.getSummary();

        String pagesRows = r.getPages().stream()
                .map(this::renderPageRow)
                .collect(Collectors.joining("\n"));

        String uncoveredRows = r.getPages().stream()
                .flatMap(p -> p.getElements().stream()
                        .filter(e -> !"COVERED".equals(e.getState()) && !"OBSERVED".equals(e.getState()))
                        .map(e -> renderUncoveredRow(p.getPageKey(), e)))
                .collect(Collectors.joining("\n"));

        return template
                .replace("{{GENERATED_AT}}",    r.getGeneratedAt().toString())
                .replace("{{PAGES_PCT}}",        pct(s.getPagesCoveragePercent()))
                .replace("{{PAGES_COLOR}}",      colorClass(s.getPagesCoveragePercent(), 80, 50))
                .replace("{{INTERACT_PCT}}",     pct(s.getInteractionPercent()))
                .replace("{{INTERACT_COLOR}}",   colorClass(s.getInteractionPercent(), 60, 40))
                .replace("{{VERIFY_PCT}}",       pct(s.getVerificationPercent()))
                .replace("{{INTERACT_W}}",       pct(s.getInteractionPercentWeighted()))
                .replace("{{VERIFY_W}}",         pct(s.getVerificationPercentWeighted()))
                .replace("{{UNMAPPED}}",         unmapped(r.getUnmappedPageObjects()))
                .replace("{{TOTAL_DECLARED}}",   str(s.getTotalDeclared()))
                .replace("{{TOTAL_OBSERVED}}",   str(s.getTotalObserved()))
                .replace("{{TOUCHED}}",          str(s.getTouched()))
                .replace("{{UNTOUCHED}}",        str(s.getUntouchedDeclared()))
                .replace("{{GHOST}}",            str(s.getGhostObserved()))
                .replace("{{NEVER_DOM}}",        str(s.getDeclaredNeverInDom()))
                .replace("{{PAGES_ROWS}}",       pagesRows)
                .replace("{{UNCOVERED_ROWS}}",   uncoveredRows);
    }

    private String renderPageRow(PageCoverage p) {
        String cls = p.interactionPercent() >= 80 ? "good"
                   : p.interactionPercent() >= 50 ? "warn" : "bad";
        return "<tr class=\"" + cls + "\">"
                + "<td>" + esc(p.getPageKey()) + "</td>"
                + "<td>" + p.getTotalElements() + "</td>"
                + "<td>" + p.getInteractedCount() + " (" + pct(p.interactionPercent()) + "%)</td>"
                + "<td>" + p.getVerifiedCount()   + " (" + pct(p.verificationPercent()) + "%)</td>"
                + "<td>" + p.getPageObjectOnlyUntouched() + "</td>"
                + "<td>" + p.getGhostCount() + "</td>"
                + "</tr>";
    }

    private String renderUncoveredRow(String pageKey, ElementCoverage e) {
        return "<tr>"
                + "<td>" + esc(pageKey) + "</td>"
                + "<td>" + esc(e.getDisplayName()) + "</td>"
                + "<td><code>" + esc(e.getLocator() != null ? e.getLocator() : e.getSelectorCanonical()) + "</code></td>"
                + "<td>" + esc(e.getState()) + "</td>"
                + "<td>" + esc(e.getSelectorResolution()) + "</td>"
                + "</tr>";
    }

    private String unmapped(java.util.List<String> classes) {
        if (classes.isEmpty()) return "";
        return "<h2>Unmapped PageObjects</h2><p>Selenide fields, but no <code>@Page</code> / <code>@Fragment</code> "
                + "/ <code>ui-coverage.pages</code> mapping — not counted:</p><ul>"
                + classes.stream().map(c -> "<li><code>" + esc(c) + "</code></li>").collect(Collectors.joining())
                + "</ul>";
    }

    // ── template ──────────────────────────────────────────────────────────────

    private String loadTemplate() throws IOException {
        try (InputStream is = getClass().getResourceAsStream("/report-template.html")) {
            if (is == null) throw new IOException("report-template.html not found in classpath");
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String pct(double v) { return String.format("%.1f", v); }
    private static String str(int v)    { return String.valueOf(v); }
    private static String colorClass(double v, double good, double warn) {
        return v >= good ? "good" : v >= warn ? "warn" : "bad";
    }
    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
    }
}
