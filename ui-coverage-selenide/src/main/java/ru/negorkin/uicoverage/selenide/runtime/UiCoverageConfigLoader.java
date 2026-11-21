package ru.negorkin.uicoverage.selenide.runtime;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds {@link UiCoverageConfig} without Spring. Sources, lowest priority first:
 * <ol>
 *   <li>{@code ui-coverage.yml} / {@code ui-coverage.yaml} on the classpath
 *       (keys under {@code ui-coverage:}, or at the root);</li>
 *   <li>{@code ui-coverage.properties} on the classpath ({@code ui-coverage.output-dir=...});</li>
 *   <li>system properties {@code -Dui-coverage.*}.</li>
 * </ol>
 * Lists: YAML arrays, comma-separated strings, or indexed keys ({@code url-patterns[0]=...}).
 * Under {@code pages.} the rest of the key is a class name and keeps its dots.
 */
public final class UiCoverageConfigLoader {

    private static final Logger LOG = LoggerFactory.getLogger(UiCoverageConfigLoader.class);

    static final String PREFIX = "ui-coverage";
    private static final Pattern INDEXED = Pattern.compile("^(.+)\\[(\\d+)]$");

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
    private static final ObjectMapper BINDER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private UiCoverageConfigLoader() {}

    public static UiCoverageConfig load() {
        return load(Thread.currentThread().getContextClassLoader(), System.getProperties());
    }

    static UiCoverageConfig load(ClassLoader cl, Properties system) {
        ObjectNode tree = JsonNodeFactory.instance.objectNode();
        for (String name : List.of("ui-coverage.yml", "ui-coverage.yaml")) {
            JsonNode yaml = readYaml(cl, name);
            if (yaml != null) merge(tree, yaml.has(PREFIX) ? yaml.get(PREFIX) : yaml);
        }
        Properties fileProps = readProperties(cl, "ui-coverage.properties");
        if (fileProps != null) merge(tree, fromProperties(fileProps));
        merge(tree, fromProperties(system));
        return bind(tree);
    }

    /** Bind a tree of kebab-case keys (no prefix) — exposed for tests and the Spring adapter. */
    static UiCoverageConfig bind(JsonNode tree) {
        try {
            return BINDER.treeToValue(tree, UiCoverageConfig.class);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid ui-coverage configuration: " + e.getMessage(), e);
        }
    }

    // ── sources ───────────────────────────────────────────────────────────────

    private static JsonNode readYaml(ClassLoader cl, String name) {
        try (InputStream in = cl.getResourceAsStream(name)) {
            if (in == null) return null;
            LOG.info("[UiCoverage] Config: {}", name);
            JsonNode node = YAML.readTree(in);
            return node != null && node.isObject() ? node : null;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + name, e);
        }
    }

    private static Properties readProperties(ClassLoader cl, String name) {
        try (InputStream in = cl.getResourceAsStream(name)) {
            if (in == null) return null;
            LOG.info("[UiCoverage] Config: {}", name);
            Properties p = new Properties();
            p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            return p;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + name, e);
        }
    }

    /** {@code ui-coverage.a.b[1]=v} → {"a": {"b": {"1": "v"}}}; other keys are ignored. */
    static ObjectNode fromProperties(Properties props) {
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        for (String key : new TreeSet<>(props.stringPropertyNames())) {
            if (!key.startsWith(PREFIX + ".")) continue;
            String rest = key.substring(PREFIX.length() + 1);
            List<String> path = new ArrayList<>();
            if (rest.startsWith("pages.")) {
                path.add("pages");
                path.add(rest.substring("pages.".length()));
            } else {
                for (String seg : rest.split("\\.")) {
                    Matcher m = INDEXED.matcher(seg);
                    if (m.matches()) { path.add(m.group(1)); path.add(m.group(2)); }
                    else path.add(seg);
                }
            }
            ObjectNode node = root;
            for (int i = 0; i < path.size() - 1; i++) {
                JsonNode child = node.get(path.get(i));
                node = child instanceof ObjectNode o ? o : node.putObject(path.get(i));
            }
            node.put(path.get(path.size() - 1), props.getProperty(key));
        }
        return root;
    }

    /** Deep merge: objects merge recursively, everything else is replaced. */
    static void merge(ObjectNode target, JsonNode source) {
        source.fields().forEachRemaining(e -> {
            JsonNode existing = target.get(e.getKey());
            if (existing instanceof ObjectNode o && e.getValue().isObject()) {
                merge(o, e.getValue());
            } else {
                target.set(e.getKey(), e.getValue().deepCopy());
            }
        });
    }
}
