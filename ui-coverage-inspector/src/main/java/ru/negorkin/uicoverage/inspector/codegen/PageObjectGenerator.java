package ru.negorkin.uicoverage.inspector.codegen;

import ru.negorkin.uicoverage.inspector.InspectedElement;
import ru.negorkin.uicoverage.inspector.PageInspection;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;
import ru.negorkin.uicoverage.selenide.engine.Locator;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle;

import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generates Selenide PageObject sources from a {@link PageInspection}:
 * one {@code @Page} class for the page and one {@code @Fragment} class per modal.
 *
 * <ul>
 *   <li>Locator style ({@code ui-coverage.inspector.locator-style}):
 *     <ul>
 *       <li>{@code AUTO} — CSS is preferred; XPath when the stable CSS would only be a class/type/tag
 *           but text or a label identifies the element;</li>
 *       <li>{@code CSS} — CSS only; XPath just for elements that have no CSS locator;</li>
 *       <li>{@code XPATH} — XPath only; CSS just for elements that have no XPath locator.</li>
 *     </ul></li>
 *   <li>Elements told apart only by an index — {@code (//button[...])[2]} or
 *       {@code tr:nth-of-type(2) > td > button} — become one {@code ElementsCollection}.</li>
 *   <li>Remaining fragile locators get a {@code TODO} to ask for a {@code data-testid}.</li>
 *   <li>Shadow DOM elements use {@code shadowCss(...)} in every style: XPath cannot cross a shadow root.</li>
 * </ul>
 */
public final class PageObjectGenerator {

    /** One generated source file. */
    public record GeneratedFile(String packageName, String className, String source) {
        public String relativePath() {
            return packageName.replace('.', '/') + "/" + className + ".java";
        }
    }

    private static final Pattern INDEXED_XPATH = Pattern.compile("^\\((.+)\\)\\[(\\d+)]$");
    private static final Pattern NTH_OF_TYPE   = Pattern.compile(":nth-of-type\\(\\d+\\)");
    private static final Set<String> WEAK_CSS = Set.of("class", "type", "tag", "path");
    private static final Set<String> TEXTUAL  = Set.of("text", "label", "value", "aria-label", "placeholder", "title");

    private final String packageName;
    private final LocatorStyle style;

    public PageObjectGenerator(String packageName) {
        this(packageName, LocatorStyle.AUTO);
    }

    public PageObjectGenerator(String packageName, LocatorStyle style) {
        this.packageName = packageName;
        this.style = style == null ? LocatorStyle.AUTO : style;
    }

    public List<GeneratedFile> generate(PageInspection page) {
        Map<String, List<InspectedElement>> modalGroups = new LinkedHashMap<>();
        Map<String, ContainerInfo> modalInfo = new LinkedHashMap<>();
        List<InspectedElement> pageElements = new ArrayList<>();

        for (InspectedElement e : page.elements()) {
            if (e.inModal()) {
                String key = modalKey(e.container());
                modalGroups.computeIfAbsent(key, k -> new ArrayList<>()).add(e);
                modalInfo.putIfAbsent(key, e.container());
            } else {
                pageElements.add(e);
            }
        }

        String pageClass = page.classNameHint() != null ? page.classNameHint() : Names.pageClassName(page.pageKey());
        Names.Scope classNames = new Names.Scope(pageClass);
        String source = page.urls().isEmpty() ? page.pageKey().getTemplate() : page.urls().get(0);

        List<GeneratedFile> files = new ArrayList<>();
        files.add(render(pageClass, "@Page(url = " + javaString(page.pageKey().getTemplate()) + ")",
                pageElements, source));

        int n = 1;
        for (var entry : modalGroups.entrySet()) {
            ContainerInfo c = modalInfo.get(entry.getKey());
            String base = Names.pascal(c.title());
            String className = classNames.unique(Names.withSuffix(base.isEmpty() ? "Modal" + n : base, "Modal"));
            String of = c.title().isBlank() ? className : c.title();
            files.add(render(className, "@Fragment(of = " + javaString(of) + ")", entry.getValue(), source));
            n++;
        }
        return files;
    }

    // ── class rendering ───────────────────────────────────────────────────────

    private record Field(String type, String name, String label, String initializer, String comment) {}

    private GeneratedFile render(String className, String classAnnotation, List<InspectedElement> elements, String source) {
        List<Field> fields = fields(elements);
        Set<String> imports = new TreeSet<>();
        Set<String> staticImports = new TreeSet<>();
        for (Field f : fields) {
            imports.add("com.codeborne.selenide." + f.type());
            String init = f.initializer();
            if (init.startsWith("$$x(")) staticImports.add("com.codeborne.selenide.Selenide.$$x");
            else if (init.startsWith("$$(")) staticImports.add("com.codeborne.selenide.Selenide.$$");
            else if (init.startsWith("$x(")) staticImports.add("com.codeborne.selenide.Selenide.$x");
            else if (init.startsWith("$(")) staticImports.add("com.codeborne.selenide.Selenide.$");
            if (init.contains("shadowCss(")) staticImports.add("com.codeborne.selenide.Selectors.shadowCss");
        }
        imports.add(classAnnotation.startsWith("@Page")
                ? "ru.negorkin.uicoverage.selenide.annotation.Page"
                : "ru.negorkin.uicoverage.selenide.annotation.Fragment");
        if (!fields.isEmpty()) imports.add("ru.negorkin.uicoverage.selenide.annotation.UiElement");

        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(packageName).append(";\n\n");
        imports.forEach(i -> sb.append("import ").append(i).append(";\n"));
        sb.append("\n");
        staticImports.forEach(i -> sb.append("import static ").append(i).append(";\n"));
        sb.append("\n/**\n")
          .append(" * Generated by UiAssistantForAQA inspector from ").append(javadocSafe(source))
          .append(" on ").append(LocalDate.now()).append(".\n")
          .append(" * Review before use: rename fields, drop what tests do not need.\n")
          .append(" */\n")
          .append(classAnnotation).append("\n")
          .append("public class ").append(className).append(" {\n");
        for (Field f : fields) {
            sb.append("\n");
            if (f.comment() != null) sb.append("    // ").append(f.comment()).append("\n");
            sb.append("    @UiElement(name = ").append(javaString(f.label())).append(")\n")
              .append("    public final ").append(f.type()).append(" ").append(f.name())
              .append(" = ").append(f.initializer()).append(";\n");
        }
        sb.append("}\n");
        return new GeneratedFile(packageName, className, sb.toString());
    }

    // ── fields ────────────────────────────────────────────────────────────────

    private List<Field> fields(List<InspectedElement> elements) {
        Names.Scope scope = new Names.Scope();
        List<Field> out = new ArrayList<>();

        // elements distinguishable only by index → one collection per base locator
        Map<String, List<InspectedElement>> indexed = new LinkedHashMap<>();
        for (InspectedElement e : elements) {
            String base = indexedBase(e);
            if (base != null) indexed.computeIfAbsent(base, k -> new ArrayList<>()).add(e);
        }
        Set<String> emittedCollections = new HashSet<>();

        for (InspectedElement e : elements) {
            String base = indexedBase(e);
            if (base != null && indexed.get(base).size() > 1) {
                if (!emittedCollections.add(base)) continue;
                String name = scope.unique(plural(fieldName(e)));
                String init = (base.startsWith("x:") ? "$$x(" : "$$(") + javaString(base.substring(2)) + ")";
                out.add(new Field("ElementsCollection", name, e.label(), init,
                        indexed.get(base).size() + " similar elements"));
                continue;
            }
            out.add(single(e, scope));
        }
        return out;
    }

    private Field single(InspectedElement e, Names.Scope scope) {
        String name = scope.unique(fieldName(e));
        if (e.inShadow()) {
            StringBuilder init = new StringBuilder("$(shadowCss(").append(javaString(e.css().value()));
            for (String host : e.shadowHosts()) init.append(", ").append(javaString(host));
            init.append("))");
            return new Field("SelenideElement", name, e.label(), init.toString(),
                    e.css().fragile() ? todo() : null);
        }
        Locator loc = choose(e, style);
        boolean xpath = loc == e.xpath();
        String init = (xpath ? "$x(" : "$(") + javaString(loc.value()) + ")";
        return new Field("SelenideElement", name, e.label(), init, comment(e, loc));
    }

    /** TODO for a fragile locator; in a strict style, also the stable locator of the other kind, if any. */
    private String comment(InspectedElement e, Locator chosen) {
        if (!chosen.fragile()) return null;
        Locator other = chosen == e.xpath() ? e.css() : e.xpath();
        if (style != LocatorStyle.AUTO && other != null && !other.fragile()) {
            return todo() + " (stable " + (other == e.xpath() ? "XPath" : "CSS") + ": " + other.value() + ")";
        }
        return todo();
    }

    static Locator choose(InspectedElement e) {
        return choose(e, LocatorStyle.AUTO);
    }

    /**
     * AUTO: CSS unless it is fragile, or merely structural while XPath identifies the element by text/label.
     * CSS / XPATH: that kind whenever present, fragile or not; the other kind only when it is missing.
     */
    static Locator choose(InspectedElement e, LocatorStyle style) {
        Locator css = e.css(), xp = e.xpath();
        switch (style) {
            case CSS:   return css != null ? css : xp;
            case XPATH: return xp != null ? xp : css;
            default:
        }
        boolean cssGood = css != null && !css.fragile();
        boolean xpGood  = xp != null && !xp.fragile();
        if (cssGood && xpGood && WEAK_CSS.contains(css.strategy()) && TEXTUAL.contains(xp.strategy())) return xp;
        if (cssGood) return css;
        if (xpGood) return xp;
        return xp != null ? xp : css;
    }

    /**
     * Collection key for an element told apart only by an index: {@code x:<xpath>} for
     * {@code (<xpath>)[n]}, {@code c:<css>} for a CSS path with {@code :nth-of-type(n)} removed.
     */
    private String indexedBase(InspectedElement e) {
        if (e.inShadow()) return null;
        Locator loc = choose(e, style);
        if (loc == null || !loc.fragile()) return null;
        if (loc == e.xpath()) {
            Matcher m = INDEXED_XPATH.matcher(loc.value());
            return m.matches() ? "x:" + m.group(1) : null;
        }
        String stripped = NTH_OF_TYPE.matcher(loc.value()).replaceAll("");
        return stripped.equals(loc.value()) || stripped.isBlank() ? null : "c:" + stripped;
    }

    private static String fieldName(InspectedElement e) {
        String suffix = Names.typeSuffix(e);
        String base = Names.camel(Names.fieldBase(e));
        if (base.isEmpty()) return Character.toLowerCase(suffix.charAt(0)) + suffix.substring(1);
        return Names.withSuffix(base, suffix);
    }

    private static String plural(String name) {
        return name.endsWith("s") ? name : name + "s";
    }

    private static String todo() {
        return "TODO: fragile locator — ask developers for a data-testid";
    }

    private static String modalKey(ContainerInfo c) {
        if (!c.title().isBlank()) return "t:" + c.title();
        return "x:" + c.xpath() + "|c:" + c.css();
    }

    // ── Java literals ─────────────────────────────────────────────────────────

    static String javaString(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '\\' -> sb.append("\\\\");
                case '"'  -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default   -> sb.append(ch);
            }
        }
        return sb.append('"').toString();
    }

    private static String javadocSafe(String s) {
        return s.replace("*/", "*&#47;");
    }
}
