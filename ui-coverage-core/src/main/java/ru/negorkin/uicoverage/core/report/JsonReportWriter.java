package ru.negorkin.uicoverage.core.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes a {@link CoverageReport} as pretty-printed JSON to the configured output path.
 */
public class JsonReportWriter {

    private final Path outputDir;
    private final ObjectMapper mapper;

    public JsonReportWriter(Path outputDir) {
        this.outputDir = outputDir;
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .enable(SerializationFeature.INDENT_OUTPUT)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public Path write(CoverageReport report) {
        try {
            Files.createDirectories(outputDir);
            Path file = outputDir.resolve("report.json");
            mapper.writeValue(file.toFile(), report);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write JSON coverage report", e);
        }
    }
}
