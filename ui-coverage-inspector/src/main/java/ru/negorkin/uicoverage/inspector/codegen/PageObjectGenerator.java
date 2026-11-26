package ru.negorkin.uicoverage.inspector.codegen;

import ru.negorkin.uicoverage.inspector.InspectedElement;
import ru.negorkin.uicoverage.inspector.PageInspection;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;
import ru.negorkin.uicoverage.selenide.engine.ElementStructure;
import ru.negorkin.uicoverage.selenide.pageobject.LocatorTemplates;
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
 *   <li>Structure from the engine ({@link ElementStructure}):
 *     <ul>
 *       <li>not unique on the page, unique in a block → the block as a field, the element from it:
 *           {@code filters = $x("//div[@class='filters']")}, {@code filtersProduct = filters.$x(".//input")};</li>
 *       <li>DB records (rows/cards with {@code data-row}, a uuid, or a unique link segment) → the list block,
 *           all records, and methods taking the record id:
 *           {@code orderRow(String id)}, {@code orderRowOpenButton(String id)};</li>
 *       <li>neither → the working fallback locator, {@code @UiElement(suggestedTestId = ...)} and a {@code TODO}:
 *           the coverage report lists it as a data-testid candidate.</li>
 *     </ul></li>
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

    /** Single page: its class and modal classes are unique among themselves. */
    public List<GeneratedFile> generate(PageInspection page) {
        String pageClass = page.classNameHint() != null ? page.classNameHint() : Names.pageClassName(page.pageKey());
        return generate(page, pageClass, new Names.Scope(pageClass));
    }

    /**
     * Generates one page of a multi-page output: {@code pageClass} from {@link #pageClassNames}, modal
     * classes made unique in {@code classNames}, shared by all pages written to the same package.
     */
    public List<GeneratedFile> generate(PageInspection page, String pageClass, Names.Scope classNames) {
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

    /**
     * Page class names for pages written together, unique in one package: the explicit hint, else the
     * name from the URL; pages whose names clash ({@code /editor}, {@code /editor/{slug}}) also name their
     * path parameters ({@code EditorBySlugPage}); a clash left after that gets a number.
     */
    public static Map<PageInspection, String> pageClassNames(List<PageInspection> pages) {
        Map<String, Long> plain = new HashMap<>();
        for (PageInspection p : pages) {
            if (p.classNameHint() == null) plain.merge(Names.pageClassName(p.pageKey()), 1L, Long::sum);
        }
        Set<String> hints = new HashSet<>();
        pages.stream().map(PageInspection::classNameHint).filter(Objects::nonNull).forEach(hints::add);

        Map<PageInspection, String> out = new LinkedHashMap<>();
        Names.Scope scope = new Names.Scope(hints.toArray(String[]::new));
        for (PageInspection p : pages) {
            if (p.classNameHint() != null) {
                out.put(p, p.classNameHint());
                continue;
            }
            String name = Names.pageClassName(p.pageKey());
            if (plain.get(name) > 1 || hints.contains(name)) name = Names.pageClassName(p.pageKey(), true);
            out.put(p, scope.unique(name));
        }
        return out;
    }

    // ── class rendering ───────────────────────────────────────────────────────

    /**
     * A field ({@code param == null}) or a method taking the record id; {@code testId} — suggested data-testid.
     */
    private record Field(String type, String name, String label, String initializer, String comment,
                         String param, String testId) {
        Field(String type, String name, String label, String initializer, String comment) {
            this(type, name, label, initializer, comment, null, null);
        }

        Field withTestId(String id, String note) {
            return new Field(type, name, label, initializer, note, param, id);
        }
    }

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
            if (f.param() != null && init.startsWith("$x(")) staticImports.add("com.codeborne.selenide.Selenide.$x");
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
            sb.append("    @UiElement(name = ").append(javaString(f.label()));
            if (f.testId() != null) sb.append(", suggestedTestId = ").append(javaString(f.testId()));
            sb.append(")\n");
            if (f.param() == null) {
                sb.append("    public final ").append(f.type()).append(" ").append(f.name())
                  .append(" = ").append(f.initializer()).append(";\n");
            } else {
                sb.append("    public ").append(f.type()).append(" ").append(f.name())
                  .append("(String ").append(f.param()).append(") {\n")
                  .append("        return ").append(f.initializer()).append(";\n")
                  .append("    }\n");
            }
        }
        sb.append("}\n");
        return new GeneratedFile(packageName, className, sb.toString());
    }

    // ── fields ────────────────────────────────────────────────────────────────

    private List<Field> fields(List<InspectedElement> captured) {
        List<InspectedElement> all = withoutDataLocators(captured);
        Names.Scope scope = new Names.Scope();
        List<Field> out = new ArrayList<>();
        Structured structured = new Structured(scope, out);

        List<InspectedElement> elements = new ArrayList<>();
        Set<InspectedElement> needTestId = new HashSet<>();
        for (InspectedElement e : all) {
            if (structuredKind(e) != null) continue;
            if (e.structure() != null && e.structure().needsTestId()) needTestId.add(e);
            // candidates for index collections: rows of a list yes, separate look-alike elements no
            if (e.structure() == null || !e.structure().needsTestId() || e.structure().repeated()) elements.add(e);
        }

        // elements distinguishable only by index → one collection per base locator
        Map<String, List<InspectedElement>> indexed = new LinkedHashMap<>();
        for (InspectedElement e : elements) {
            String base = indexedBase(e);
            if (base != null) indexed.computeIfAbsent(base, k -> new ArrayList<>()).add(e);
        }
        Set<String> emittedCollections = new HashSet<>();

        Set<String> listShapes = new HashSet<>();
        for (InspectedElement e : all) {            // page order
            String kind = structuredKind(e);
            if (kind == null && needTestId.contains(e) && e.structure().repeated() && !e.attr("cssPath").isBlank()) {
                // rows of a list without ids: one collection for the list, one data-testid suggestion
                if (!listShapes.add(shape(e.attr("cssPath")))) continue;
                String base = indexedBase(e);
                if (base != null) {
                    String init = (base.startsWith("x:") ? "$$x(" : "$$(") + javaString(base.substring(2)) + ")";
                    out.add(structured.testId(new Field("ElementsCollection", scope.unique(plural(fieldName(e))),
                            e.label(), init, null), e));
                    continue;
                }
            }
            if ("record".equals(kind)) { structured.record(e, e.structure()); continue; }
            if ("block".equals(kind))  { structured.block(e, e.structure()); continue; }
            // two "Export" buttons with no block are two elements, each needs its own data-testid
            boolean separate = needTestId.contains(e) && !e.structure().repeated();
            String base = separate ? null : indexedBase(e);
            if (base != null && isCollection(indexed.get(base))) {
                if (!emittedCollections.add(base)) continue;
                String name = scope.unique(plural(fieldName(e)));
                String init = (base.startsWith("x:") ? "$$x(" : "$$(") + javaString(base.substring(2)) + ")";
                Field f = new Field("ElementsCollection", name, e.label(), init,
                        indexed.get(base).size() + " similar elements");
                out.add(needTestId.contains(e) ? structured.testId(f, e) : f);
                continue;
            }
            Field f = single(e, scope);
            out.add(needTestId.contains(e) ? structured.testId(f, e) : f);
        }
        return out;
    }

    /**
     * One place on the page, located differently in different visits (another author's name, another count)
     * — the locator leaned on data. Keep one element for that place, located without content.
     * Place: the structural DOM path; for a record — block, record template and the inner locator without literals.
     */
    static List<InspectedElement> withoutDataLocators(List<InspectedElement> captured) {
        // A list seen with a single record (no siblings, so no record structure) is the same place as the
        // records seen in other visits: keep only the record version.
        Set<String> recordShapes = new HashSet<>();
        for (InspectedElement e : captured) {
            if (isListItem(e) && !e.attr("cssPath").isBlank()) recordShapes.add(shape(e.attr("cssPath")));
        }
        List<InspectedElement> elements = new ArrayList<>();
        for (InspectedElement e : captured) {
            boolean record = isListItem(e);
            if (!record && !e.attr("cssPath").isBlank() && recordShapes.contains(shape(e.attr("cssPath")))) continue;
            elements.add(e);
        }
        Map<String, List<InspectedElement>> byPlace = new LinkedHashMap<>();
        for (InspectedElement e : elements) byPlace.computeIfAbsent(place(e), k -> new ArrayList<>()).add(e);
        List<InspectedElement> out = new ArrayList<>();
        for (InspectedElement e : elements) {
            List<InspectedElement> same = byPlace.get(place(e));
            if (same.size() < 2 || same.stream().map(InspectedElement::key).distinct().count() < 2
                    || differentStates(same)) {
                out.add(e);
            } else if (same.get(0) == e) {
                out.add(e.withoutContent());       // once per place
            }
        }
        return out;
    }

    /**
     * A few different UI labels at one place ("Sign in" when logged out, "New Article" when logged in) are
     * different elements of different states, not data: data gives many values (every visit another author).
     */
    private static boolean differentStates(List<InspectedElement> same) {
        List<String> labels = same.stream().map(x -> x.attr("text").trim()).distinct().toList();
        return labels.size() <= MAX_STATES
                && labels.stream().noneMatch(l -> l.isEmpty() || InspectedElement.looksLikeData(l));
    }

    private static final int MAX_STATES = 3;

    /** In a record, or in a row of a list without ids. */
    private static boolean isListItem(InspectedElement e) {
        ElementStructure st = e.structure();
        return st != null && (st.inRecord() || (st.needsTestId() && st.repeated()));
    }

    /** Structural path without positions: the same element in any record of a list. */
    private static String shape(String cssPath) {
        return cssPath.replaceAll(":nth-of-type\\(\\d+\\)", "");
    }

    private static String place(InspectedElement e) {
        ElementStructure st = e.structure();
        if (st != null && st.inRecord() && st.inner() != null) {
            String inner = st.inner().xpath().replaceAll("'[^']*'|\"[^\"]*\"", "''");
            return "r|" + (st.block() != null ? st.block().xpath() : "") + "|" + st.row() + "|" + inner;
        }
        String path = e.attr("cssPath");
        return path.isBlank() ? "k|" + e.key() : "p|" + String.join(" >>> ", e.shadowHosts()) + "|" + path;
    }

    private static String structuredKind(InspectedElement e) {
        ElementStructure st = e.structure();
        if (st == null || st.inner() == null) return null;
        if (st.inRecord()) return "record";
        if (st.inBlock() && st.block() != null) return "block";
        return null;
    }

    /** Blocks and records of one class: block fields are shared, members are emitted once per locator. */
    private final class Structured {
        private final Names.Scope scope;
        private final List<Field> out;
        private final Map<String, String> blockFields = new HashMap<>();    // block xpath → field name
        private final Map<String, String> blockLabels = new HashMap<>();
        private final Map<String, String> rowMethods = new HashMap<>();     // block|row → method name
        private final Set<String> emitted = new HashSet<>();
        private final Set<String> testIds = new HashSet<>();

        Structured(Names.Scope scope, List<Field> out) {
            this.scope = scope;
            this.out = out;
        }

        /** Field for a block (once), returns its name. */
        private String blockField(ElementStructure.Block b) {
            return blockFields.computeIfAbsent(b.xpath(), x -> {
                String label = blockLabel(b);
                blockLabels.put(x, label);
                String name = scope.unique(Names.camel(Names.transliterate(label)).isEmpty()
                        ? "block" : Names.camel(Names.transliterate(label)));
                boolean css = style == LocatorStyle.CSS && b.css() != null;
                String init = css ? "$(" + javaString(b.css()) + ")" : "$x(" + javaString(b.xpath()) + ")";
                out.add(new Field("SelenideElement", name, label, init, null));
                return name;
            });
        }

        void block(InspectedElement e, ElementStructure st) {
            if (!emitted.add("b|" + st.block().xpath() + "|" + st.inner().xpath())) return;
            String block = blockField(st.block());
            String label = innerLabel(e, st.inner());
            String name = scope.unique(block + Names.pascal(Names.transliterate(label))
                    + suffixIfMissing(label, Names.typeSuffix(e)));
            Field f = new Field("SelenideElement", name, blockLabels.get(st.block().xpath()) + ": " + label,
                    block + ".$x(" + javaString(st.inner().xpath()) + ")", null);
            out.add("path".equals(st.inner().strategy()) ? testId(f, e) : f);     // only its position: fragile
        }

        void record(InspectedElement e, ElementStructure st) {
            String key = (st.block() != null ? st.block().xpath() : "") + "|" + st.row();
            String row = rowMethods.computeIfAbsent(key, k -> rowMembers(st));
            if (row == null || ".".equals(st.inner().xpath())) return;
            if (!emitted.add("r|" + key + "|" + st.inner().xpath())) return;
            String label = innerLabel(e, st.inner());
            String name = scope.unique(row + Names.pascal(Names.transliterate(label))
                    + suffixIfMissing(label, Names.typeSuffix(e)));
            String param = paramName(st);
            Field f = new Field("SelenideElement", name, rowLabel(st) + ": " + label,
                    row + "(" + param + ").$x(" + javaString(st.inner().xpath()) + ")", null, param, null);
            out.add("path".equals(st.inner().strategy()) ? testId(f, e) : f);
        }

        /** List block, collection of all records, method for one record; returns the method name. */
        private String rowMembers(ElementStructure st) {
            String rowAny = LocatorTemplates.anyValueXpath(".//" + st.row());
            if (rowAny == null) return null;
            String block = st.block() != null ? blockField(st.block()) : null;
            String base = rowBase(st, block);
            String method = scope.unique(base);
            String rows = scope.unique(plural(base));
            String label = rowLabel(st);
            out.add(new Field("ElementsCollection", rows, label + " (все)",
                    block != null ? block + ".$$x(" + javaString(rowAny) + ")"
                            : "$$x(" + javaString(rowAny.substring(1)) + ")", null));
            String template = javaString((block != null ? ".//" : "//") + st.row());
            String param = paramName(st);
            String via = switch (st.idAttr() == null ? "" : st.idAttr()) {
                case "href" -> "id — часть ссылки " + st.idTemplate().replace("%s", "{id}") + ", напр. " + st.id();
                case "text" -> "number — номер элемента (текст), напр. " + st.id();
                default -> "id — значение " + st.idAttr() + ", напр. " + st.id() + " (в тесте: id созданной записи)";
            };
            out.add(new Field("SelenideElement", method, label,
                    (block != null ? block + ".$x(" : "$x(") + "String.format(" + template + ", " + param + "))",
                    via, param, null));
            return method;
        }

        /** Field with a suggested data-testid: no parent block makes it unique. */
        Field testId(Field f, InspectedElement e) {
            String named = e.label();
            if (named.equals(e.tag()) && e.xpath() != null) {     // no label (or only data): the class says more
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("@class, '([^']+)'").matcher(e.xpath().value());
                if (m.find()) named = m.group(1);
            }
            String base = Names.transliterate(named).toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
            String type = Names.typeSuffix(e).toLowerCase(Locale.ROOT);
            String id = base.isEmpty() ? type : base.endsWith(type) ? base : base + "-" + type;
            String unique = id;
            for (int i = 2; !testIds.add(unique); i++) unique = id + "-" + i;
            return f.withTestId(unique, "TODO: нужен data-testid=\"" + unique
                    + "\" — ни уникального локатора, ни родительского блока (кандидат в отчёте покрытия)");
        }

        private String rowLabel(ElementStructure st) {
            String tag = st.row().replaceAll("\\[.*$", "");
            if (tag.contains("-")) return tag.replaceFirst("^app-", "");
            return st.block() != null ? blockLabel(st.block()) + ": запись" : tag + ": запись";
        }

        private String rowBase(ElementStructure st, String block) {
            String tag = st.row().replaceAll("\\[.*$", "");
            if (tag.contains("-")) return Names.camel(tag.replaceFirst("^app-", ""));
            String owner = block != null ? singular(block) : tag;
            return owner + ("text".equals(st.idAttr()) ? "Item" : "Row");
        }

        private String paramName(ElementStructure st) {
            return "text".equals(st.idAttr()) ? "number" : "id";
        }
    }

    private static String blockLabel(ElementStructure.Block b) {
        String n = b.name() == null ? "" : b.name().trim();
        return n.isEmpty() ? "block" : n.replaceFirst("^app-", "");
    }

    /**
     * Name of an element inside a block/record: its text if that is the same in every record (verified by the
     * engine: text strategy), else what the locator says — the class, or the element type.
     */
    private static String innerLabel(InspectedElement e, ElementStructure.Inner inner) {
        String strategy = inner.strategy() == null ? "" : inner.strategy();
        switch (strategy) {
            case "text", "aria-label", "placeholder", "title", "alt", "value", "label", "name", "testid", "id":
                return e.label();
            case "class": {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("@class, '([^']+)'").matcher(inner.xpath());
                if (m.find() && !GENERIC_CLASS.matcher(m.group(1)).matches()) return m.group(1);
                break;
            }
            default:
        }
        return Names.typeSuffix(e);
    }

    /** Classes that say nothing about the element's role: btn, button, link, icon… */
    private static final java.util.regex.Pattern GENERIC_CLASS =
            java.util.regex.Pattern.compile("(?i)(btn|button|link|icon|nav-link|item|el|control)(-[a-z]+)?");

    private static String suffixIfMissing(String label, String suffix) {
        return Names.camel(Names.transliterate(label)).toLowerCase(Locale.ROOT).endsWith(suffix.toLowerCase(Locale.ROOT))
                ? "" : suffix;
    }

    private static String singular(String name) {
        if (name.endsWith("ies")) return name.substring(0, name.length() - 3) + "y";
        if (name.endsWith("s") && name.length() > 3) return name.substring(0, name.length() - 1);
        return name;
    }

    /**
     * A group becomes a collection only if the base locator finds exactly its members: otherwise
     * {@code $$(base)} would also return elements that are not in the group (other buttons of the
     * same class, which got their own, better locator).
     */
    private boolean isCollection(List<InspectedElement> group) {
        if (group.size() < 2) return false;
        for (InspectedElement e : group) {
            int of = choose(e, style).of();
            if (of != 0 && of != group.size()) return false;   // 0: snapshot of an older engine — unknown
        }
        return true;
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
