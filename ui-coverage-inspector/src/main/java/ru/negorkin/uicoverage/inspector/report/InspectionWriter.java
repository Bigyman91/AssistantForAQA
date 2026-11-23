package ru.negorkin.uicoverage.inspector.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import ru.negorkin.uicoverage.inspector.InspectedElement;
import ru.negorkin.uicoverage.inspector.PageInspection;
import ru.negorkin.uicoverage.inspector.codegen.PageObjectGenerator;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle;
import ru.negorkin.uicoverage.selenide.engine.Locator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * Writes inspection results:
 * <pre>
 * out/elements.json                 machine-readable: elements, selectors, modals, PageObject diff
 * out/elements.md                   tables per page and container + "not in PageObject" / "never found"
 * out/pageobjects/&lt;package&gt;/*.java  generated PageObject drafts
 * </pre>
 */
public class InspectionWriter {

    private final String basePackage;
    private final LocatorStyle locatorStyle;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public InspectionWriter(String basePackage) {
        this(basePackage, LocatorStyle.AUTO);
    }

    public InspectionWriter(String basePackage, LocatorStyle locatorStyle) {
        this.basePackage = basePackage;
        this.locatorStyle = locatorStyle;
    }

    public void write(List<PageInspection> pages, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        writeJson(pages, outDir.resolve("elements.json"));
        Files.writeString(outDir.resolve("elements.md"), markdown(pages), StandardCharsets.UTF_8);

        PageObjectGenerator generator = new PageObjectGenerator(basePackage, locatorStyle);
        Path sources = outDir.resolve("pageobjects");
        for (PageInspection page : pages) {
            for (PageObjectGenerator.GeneratedFile f : generator.generate(page)) {
                Path file = sources.resolve(f.relativePath());
                Files.createDirectories(file.getParent());
                Files.writeString(file, f.source(), StandardCharsets.UTF_8);
            }
        }
    }

    // ── JSON ──────────────────────────────────────────────────────────────────

    private void writeJson(List<PageInspection> pages, Path file) throws IOException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (PageInspection p : pages) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pageKey", p.pageKey().getTemplate());
            m.put("urls", p.urls());
            m.put("modals", p.modals());
            m.put("elements", p.elements().stream().map(InspectionWriter::elementJson).toList());
            if (p.hasPageObjects()) {
                m.put("undeclared", p.undeclaredElements().stream().map(InspectedElement::label).toList());
                m.put("missingFields", p.missingFields());
            }
            out.add(m);
        }
        json.writeValue(file.toFile(), Map.of("generatedAt", Instant.now().toString(), "pages", out));
    }

    private static Map<String, Object> elementJson(InspectedElement e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", e.label());
        m.put("tag", e.tag());
        m.put("container", e.container() == null ? null
                : Map.of("type", e.container().type(), "title", e.container().title()));
        m.put("css", e.css());
        m.put("xpath", e.xpath());
        if (e.inShadow()) m.put("shadowHosts", e.shadowHosts());
        m.put("visible", e.visible());
        m.put("source", e.source());
        m.put("coveredBy", e.coveredBy());
        m.put("attributes", e.attributes());
        return m;
    }

    // ── Markdown ──────────────────────────────────────────────────────────────

    static String markdown(List<PageInspection> pages) {
        StringBuilder sb = new StringBuilder("# UI inspector\n\n");
        for (PageInspection p : pages) {
            sb.append("## ").append(p.pageKey().getTemplate()).append("\n\n");
            if (!p.urls().isEmpty()) sb.append("URL: ").append(p.urls().get(0)).append("\n\n");

            Map<String, List<InspectedElement>> byContainer = new LinkedHashMap<>();
            for (InspectedElement e : p.elements()) {
                byContainer.computeIfAbsent(containerTitle(e), k -> new ArrayList<>()).add(e);
            }
            for (var group : byContainer.entrySet()) {
                sb.append("### ").append(group.getKey()).append("\n\n")
                  .append("| Имя | CSS | XPath | Стабильность | Видим | В PageObject |\n")
                  .append("|---|---|---|---|---|---|\n");
                for (InspectedElement e : group.getValue()) {
                    sb.append("| ").append(cell(e.label()))
                      .append(" | ").append(cssCell(e))
                      .append(" | ").append(code(e.xpath()))
                      .append(" | ").append(stability(e))
                      .append(" | ").append(e.visible() ? "да" : "нет")
                      .append(" | ").append(e.coveredBy().isEmpty() ? "—" : cell(String.join(", ", e.coveredBy())))
                      .append(" |\n");
                }
                sb.append("\n");
            }

            if (p.hasPageObjects()) {
                sb.append("### Сравнение с PageObject\n\n");
                List<InspectedElement> undeclared = p.undeclaredElements();
                sb.append("**Нет в PageObject (кандидаты на добавление): ").append(undeclared.size()).append("**\n\n");
                for (InspectedElement e : undeclared) {
                    sb.append("- ").append(cell(e.label())).append(" — ").append(code(preferred(e))).append("\n");
                }
                Map<String, String> missing = p.missingFields();
                sb.append("\n**Поля PageObject, не найденные на странице: ").append(missing.size()).append("**\n\n");
                missing.forEach((field, loc) -> sb.append("- `").append(field).append("` — `").append(loc).append("`\n"));
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    private static String containerTitle(InspectedElement e) {
        if (e.container() == null) return "Страница";
        String type = switch (e.container().type()) {
            case "modal" -> "Модалка";
            case "form" -> "Форма";
            case "nav" -> "Навигация";
            case "header" -> "Шапка";
            case "footer" -> "Подвал";
            case "tab" -> "Вкладка";
            default -> "Секция";
        };
        return e.container().title().isBlank() ? type : type + " «" + e.container().title() + "»";
    }

    private static Locator preferred(InspectedElement e) {
        if (e.css() != null && !e.css().fragile()) return e.css();
        return e.xpath() != null ? e.xpath() : e.css();
    }

    private static String stability(InspectedElement e) {
        boolean cssOk = e.css() != null && !e.css().fragile();
        boolean xpOk  = e.xpath() != null && !e.xpath().fragile();
        if (cssOk || xpOk) return "стабильный";
        return "⚠ хрупкий";
    }

    /** Shadow DOM: {@code #host >>> button} — CSS alone would not find the element. */
    private static String cssCell(InspectedElement e) {
        if (!e.inShadow() || e.css() == null) return code(e.css());
        String path = String.join(" >>> ", e.shadowHosts()) + " >>> " + e.css().value();
        return "`" + path.replace("|", "\\|").replace("`", "'") + "`";
    }

    private static String code(Locator l) {
        return l == null ? "—" : "`" + l.value().replace("|", "\\|").replace("`", "'") + "`";
    }

    private static String cell(String s) {
        return s.replace("|", "\\|").replace("\n", " ");
    }
}
