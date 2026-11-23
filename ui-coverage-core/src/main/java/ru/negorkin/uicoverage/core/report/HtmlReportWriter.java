package ru.negorkin.uicoverage.core.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import ru.negorkin.uicoverage.core.model.PageScreenshot;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes {@code report.html}: one self-contained file (data and page screenshots embedded) that renders
 * the visual report in the browser — pages with element boxes over the screenshot, filters by state and
 * by test, element and test tables. Template: {@code report-template.html}.
 */
public class HtmlReportWriter {

    /** Stop embedding screenshots past this total, so the HTML stays openable. */
    private static final long MAX_EMBEDDED_BYTES = 25L * 1024 * 1024;

    private final Path outputDir;
    private final ObjectMapper json = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public HtmlReportWriter(Path outputDir) {
        this.outputDir = outputDir;
    }

    public Path write(CoverageReport report) {
        try {
            Files.createDirectories(outputDir);
            String html = loadTemplate()
                    .replace("/*{{DATA}}*/null", safeForScript(json.writeValueAsString(report)))
                    .replace("/*{{SHOTS}}*/null", safeForScript(json.writeValueAsString(screenshots(report))));
            Path file = outputDir.resolve("report.html");
            Files.writeString(file, html, StandardCharsets.UTF_8);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write HTML coverage report", e);
        }
    }

    /** file name → data URI of the page screenshots referenced by the report. */
    private Map<String, String> screenshots(CoverageReport report) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        long total = 0;
        for (PageCoverage page : report.getPages()) {
            PageScreenshot shot = page.getScreenshot();
            if (shot == null || out.containsKey(shot.file())) continue;
            Path f = outputDir.resolve("screenshots").resolve(shot.file());
            if (!Files.isRegularFile(f)) continue;
            byte[] bytes = Files.readAllBytes(f);
            total += bytes.length;
            if (total > MAX_EMBEDDED_BYTES) {
                out.put(shot.file(), "screenshots/" + shot.file());   // too big: link instead of embedding
                continue;
            }
            out.put(shot.file(), "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes));
        }
        return out;
    }

    /** JSON inside {@code <script>}: never let data close the tag. */
    private static String safeForScript(String jsonText) {
        return jsonText.replace("</", "<\\/").replace("<!--", "<\\!--");
    }

    private String loadTemplate() throws IOException {
        try (InputStream is = getClass().getResourceAsStream("/report-template.html")) {
            if (is == null) throw new IOException("report-template.html not found in classpath");
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
