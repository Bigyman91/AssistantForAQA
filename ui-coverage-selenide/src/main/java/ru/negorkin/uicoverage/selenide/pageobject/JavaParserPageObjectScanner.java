package ru.negorkin.uicoverage.selenide.pageobject;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.*;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.selenide.annotation.Fragment;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Scans PageObject source files using JavaParser to build the static inventory.
 *
 * <p>For each class annotated with {@link Page} (or {@link Fragment}), it walks
 * all fields typed {@code SelenideElement} or {@code ElementsCollection} in the
 * class and all its ancestors that are found within the configured source roots.</p>
 *
 * <p>Locator extraction priority per field:</p>
 * <ol>
 *   <li>Selenide initializer, incl. chains and {@code By}-helpers — see {@link SelenideLocatorParser}.</li>
 *   <li>{@code @FindBy} annotation attributes.</li>
 *   <li>Java field name as {@code FIELD_NAME} fallback ("dynamic": cannot be located in the browser).</li>
 * </ol>
 *
 * <p>Every field is merged into {@link CoverageInventory} and registered in
 * {@link PageObjectRegistry}, which the DOM scanner uses to locate fields on live pages.</p>
 */
public class JavaParserPageObjectScanner {

    private static final Logger LOG = LoggerFactory.getLogger(JavaParserPageObjectScanner.class);

    private static final Set<String> SELENIDE_ELEMENT_TYPES =
            Set.of("SelenideElement", "ElementsCollection");

    private final List<Path>     sourceRoots;
    private final List<String>   basePackages;
    private final boolean        followInheritance;
    private final int            maxInheritanceDepth;
    private final Map<String, String> pageOverrides;   // className -> urlTemplate
    private final UrlNormalizer  urlNormalizer;
    private final CoverageInventory inventory;
    private final PageObjectRegistry registry;

    private boolean warnOnUnannotated = true;
    /** Classes with Selenide fields but no page mapping (qualified names). */
    private final Set<String> unmappedCandidates = new LinkedHashSet<>();
    /** Simple names of classes reached as superclasses of mapped PageObjects. */
    private final Set<String> usedAsParent = new HashSet<>();
    private List<String> unmapped = List.of();

    public JavaParserPageObjectScanner(List<Path> sourceRoots,
                                       List<String> basePackages,
                                       boolean followInheritance,
                                       int maxInheritanceDepth,
                                       Map<String, String> pageOverrides,
                                       UrlNormalizer urlNormalizer,
                                       CoverageInventory inventory) {
        this(sourceRoots, basePackages, followInheritance, maxInheritanceDepth, pageOverrides,
             urlNormalizer, inventory, new PageObjectRegistry());
    }

    public JavaParserPageObjectScanner(List<Path> sourceRoots,
                                       List<String> basePackages,
                                       boolean followInheritance,
                                       int maxInheritanceDepth,
                                       Map<String, String> pageOverrides,
                                       UrlNormalizer urlNormalizer,
                                       CoverageInventory inventory,
                                       PageObjectRegistry registry) {
        this.sourceRoots         = sourceRoots != null ? sourceRoots : List.of();
        this.basePackages        = basePackages != null ? basePackages : List.of();
        this.followInheritance   = followInheritance;
        this.maxInheritanceDepth = maxInheritanceDepth > 0 ? maxInheritanceDepth : 5;
        this.pageOverrides       = pageOverrides != null ? pageOverrides : Map.of();
        this.urlNormalizer       = urlNormalizer;
        this.inventory           = inventory;
        this.registry            = registry != null ? registry : new PageObjectRegistry();
    }

    public PageObjectRegistry registry() {
        return registry;
    }

    /** Log a warning for every PageObject-like class that is not mapped to a page. */
    public void setWarnOnUnannotated(boolean warn) {
        this.warnOnUnannotated = warn;
    }

    /**
     * Classes declaring {@code SelenideElement}/{@code ElementsCollection} fields without {@code @Page},
     * {@code @Fragment} or a {@code ui-coverage.pages} entry — and not used as a base class of a mapped
     * PageObject. Their fields are not part of the inventory. Available after {@link #scan()}.
     */
    public List<String> unmappedClasses() {
        return unmapped;
    }

    // ── public API ────────────────────────────────────────────────────────────

    public int scan() {
        List<Path> javaFiles = collectJavaFiles();
        int count = 0;
        for (Path file : javaFiles) {
            count += processFile(file);
        }
        LOG.info(String.format("[UiCoverage] PageObject scan: %d elements added from %d files.",
                count, javaFiles.size()));
        unmapped = unmappedCandidates.stream()
                .filter(fqn -> !usedAsParent.contains(fqn.substring(fqn.lastIndexOf('.') + 1)))
                .toList();
        if (warnOnUnannotated) {
            for (String cls : unmapped) {
                LOG.warn("[UiCoverage] {} has Selenide fields but no @Page / @Fragment / ui-coverage.pages mapping"
                        + " — its elements are not counted.", cls);
            }
        }
        return count;
    }

    // ── file collection ───────────────────────────────────────────────────────

    private List<Path> collectJavaFiles() {
        List<Path> result = new ArrayList<>();
        for (Path root : sourceRoots) {
            if (!Files.exists(root)) continue;
            for (String pkg : basePackages.isEmpty() ? List.of("") : basePackages) {
                Path dir = pkg.isBlank() ? root
                        : root.resolve(pkg.replace('.', '/'));
                if (!Files.exists(dir)) continue;
                try {
                    Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (file.toString().endsWith(".java")) result.add(file);
                            return FileVisitResult.CONTINUE;
                        }
                    });
                } catch (IOException e) {
                    LOG.warn("[UiCoverage] Cannot walk " + dir + ": " + e.getMessage());
                }
            }
        }
        return result;
    }

    // ── file processing ───────────────────────────────────────────────────────

    private int processFile(Path file) {
        CompilationUnit cu;
        try {
            cu = StaticJavaParser.parse(file);
        } catch (IOException e) {
            LOG.warn("[UiCoverage] Cannot parse " + file + ": " + e.getMessage());
            return 0;
        }

        int count = 0;
        for (ClassOrInterfaceDeclaration cls : cu.findAll(ClassOrInterfaceDeclaration.class)) {
            count += processClass(cls, cu, file, 0);
        }
        return count;
    }

    private int processClass(ClassOrInterfaceDeclaration cls,
                              CompilationUnit cu,
                              Path sourceFile,
                              int depth) {
        if (depth > maxInheritanceDepth) return 0;

        PageKey pageKey = resolvePageKey(cls, cu);
        if (pageKey == null) {          // neither @Page nor @Fragment
            if (hasSelenideFields(cls)) unmappedCandidates.add(qualifiedClassName(cls, cu));
            return 0;
        }
        registerAliases(cls, pageKey);

        return processClassWithKey(cls, cu, sourceFile, pageKey, depth, members(cls, cu));
    }

    /**
     * {@code @Page(url = "/reviews", aliases = {"/reviews/{id}"})}: fields declared for one route also
     * apply on the aliases — e.g. a drawer or a modal on {@code /reviews/{id}} that belongs to the list page.
     */
    private void registerAliases(ClassOrInterfaceDeclaration cls, PageKey pageKey) {
        var pageAnn = cls.getAnnotationByClass(Page.class);
        if (pageAnn.isEmpty()) return;
        for (String alias : extractAnnotationStringValues(pageAnn.get(), "aliases")) {
            if (!urlNormalizer.addAlias(alias, pageKey.getTemplate())) {
                LOG.warn("[UiCoverage] Ignoring alias {} of {}: alias must be a concrete template different from {}",
                        alias, cls.getNameAsString(), pageKey.getTemplate());
            }
        }
    }

    /**
     * Process a class using an already-resolved {@code pageKey}.
     * Used when traversing superclasses that don't carry their own {@code @Page}.
     */
    private int processClassWithKey(ClassOrInterfaceDeclaration cls,
                                    CompilationUnit cu,
                                    Path sourceFile,
                                    PageKey pageKey,
                                    int depth,
                                    SelenideLocatorParser.Members members) {
        if (depth > maxInheritanceDepth) return 0;

        int count = 0;

        // process fields declared in this class
        for (FieldDeclaration field : cls.getFields()) {
            count += processField(field, pageKey, cls.getNameAsString(), sourceFile, members);
        }
        // and methods returning an element: orderRow(String id) { return orders.$x(String.format(...)); }
        for (MethodDeclaration method : cls.getMethods()) {
            count += processMethod(method, pageKey, cls.getNameAsString(), sourceFile, members);
        }

        // follow superclass if present and followInheritance is on
        if (followInheritance && !cls.getExtendedTypes().isEmpty()) {
            ClassOrInterfaceType superType = cls.getExtendedTypes().get(0);
            String superName = superType.getNameAsString();
            usedAsParent.add(superName.substring(superName.lastIndexOf('.') + 1));
            // qualified via the child's imports / package first: works without base-packages
            Path superFile = findClassFile(resolveQualifiedName(superName, cu));
            if (superFile == null) superFile = findClassFile(superName);
            if (superFile == null) {
                // no sources (base class from a jar): fields via reflection — @FindBy yes, $(...) no
                count += processReflectively(resolveQualifiedName(superName, cu), pageKey, depth + 1);
            }
            if (superFile != null) {
                try {
                    CompilationUnit superCu = StaticJavaParser.parse(superFile);
                    for (ClassOrInterfaceDeclaration superCls
                            : superCu.findAll(ClassOrInterfaceDeclaration.class)) {
                        if (superCls.getNameAsString().equals(superName)) {
                            // pass inherited pageKey — superclass may not have @Page
                            count += processClassWithKey(superCls, superCu, superFile, pageKey, depth + 1, members);
                            break;
                        }
                    }
                } catch (IOException e) {
                    LOG.debug("[UiCoverage] Cannot parse superclass " + superName + ": " + e.getMessage());
                }
            }
        }
        return count;
    }

    private int processField(FieldDeclaration field,
                              PageKey pageKey,
                              String className,
                              Path sourceFile,
                              SelenideLocatorParser.Members members) {
        // check @UiElement(ignore=true)
        if (hasIgnore(field)) return 0;

        // must be SelenideElement or ElementsCollection
        String typeName = field.getElementType().asString();
        if (!SELENIDE_ELEMENT_TYPES.contains(typeName)) return 0;

        boolean collection = "ElementsCollection".equals(typeName);
        int count = 0;
        for (VariableDeclarator var : field.getVariables()) {
            String fieldName = var.getNameAsString();
            PoLocator locator = var.getInitializer()
                    .flatMap(init -> SelenideLocatorParser.parse(init, members))
                    .or(() -> SelenideLocatorParser.fromFindBy(findByAttributes(field), collection))
                    .orElse(null);
            String at = sourceFile == null ? null
                    : displayPath(sourceFile) + ":" + var.getBegin().map(p -> p.line).orElse(0);
            count += register(pageKey, className, fieldName, resolveDisplayName(field, fieldName), locator, at,
                    expectedStates(field), suggestedTestId(field));
        }
        return count;
    }

    /**
     * A method returning {@code SelenideElement} / {@code ElementsCollection} with a single {@code return}:
     * an element addressed by a parameter, {@code orderRow(String id)}. Its locator matches the element for
     * any parameter value, so the method counts as covered whichever record a test used.
     */
    private int processMethod(MethodDeclaration method,
                              PageKey pageKey,
                              String className,
                              Path sourceFile,
                              SelenideLocatorParser.Members members) {
        if (method.isStatic() || hasIgnore(method)) return 0;
        if (!SELENIDE_ELEMENT_TYPES.contains(method.getType().asString())) return 0;
        Optional<Expression> returned = returnedExpression(method);
        if (returned.isEmpty()) return 0;
        String name = method.getNameAsString();
        PoLocator locator = SelenideLocatorParser.parse(returned.get(), members).orElse(null);
        if (locator == null) return 0;          // not a locator we understand: not an element of the page
        String at = sourceFile == null ? null
                : displayPath(sourceFile) + ":" + method.getBegin().map(p -> p.line).orElse(0);
        return register(pageKey, className, name, resolveDisplayName(method, name), locator, at,
                expectedStates(method), suggestedTestId(method));
    }

    /** {@code return <expr>;} as the only statement of the body. */
    private static Optional<Expression> returnedExpression(MethodDeclaration method) {
        return method.getBody()
                .filter(b -> b.getStatements().size() == 1)
                .map(b -> b.getStatement(0))
                .filter(st -> st instanceof com.github.javaparser.ast.stmt.ReturnStmt)
                .flatMap(st -> ((com.github.javaparser.ast.stmt.ReturnStmt) st).getExpression());
    }

    /**
     * Fields and element-returning methods of {@code cls} and its superclasses (with sources) — what a
     * locator can refer to: {@code filters.$x(...)}, {@code orderRow(id).$x(...)}, String constants.
     */
    private SelenideLocatorParser.Members members(ClassOrInterfaceDeclaration cls, CompilationUnit cu) {
        Map<String, Expression> fields = new HashMap<>();
        Map<String, Expression> methods = new HashMap<>();
        collectMembers(cls, cu, fields, methods, 0);
        return new SelenideLocatorParser.Members() {
            @Override public Optional<Expression> field(String name)  { return Optional.ofNullable(fields.get(name)); }
            @Override public Optional<Expression> method(String name) { return Optional.ofNullable(methods.get(name)); }
        };
    }

    private void collectMembers(ClassOrInterfaceDeclaration cls, CompilationUnit cu,
                                Map<String, Expression> fields, Map<String, Expression> methods, int depth) {
        if (depth > maxInheritanceDepth) return;
        for (FieldDeclaration f : cls.getFields()) {
            for (VariableDeclarator v : f.getVariables()) {
                v.getInitializer().ifPresent(init -> fields.putIfAbsent(v.getNameAsString(), init));
            }
        }
        for (MethodDeclaration m : cls.getMethods()) {
            returnedExpression(m).ifPresent(e -> methods.putIfAbsent(m.getNameAsString(), e));
        }
        if (cls.getExtendedTypes().isEmpty()) return;
        String superName = cls.getExtendedTypes().get(0).getNameAsString();
        Path superFile = findClassFile(resolveQualifiedName(superName, cu));
        if (superFile == null) superFile = findClassFile(superName);
        if (superFile == null) return;
        try {
            CompilationUnit superCu = StaticJavaParser.parse(superFile);
            for (ClassOrInterfaceDeclaration superCls : superCu.findAll(ClassOrInterfaceDeclaration.class)) {
                if (superCls.getNameAsString().equals(superName)) {
                    collectMembers(superCls, superCu, fields, methods, depth + 1);
                    return;
                }
            }
        } catch (IOException e) {
            LOG.debug("[UiCoverage] Cannot parse superclass " + superName + ": " + e.getMessage());
        }
    }

    /** Add one field to the inventory and the registry. */
    private int register(PageKey pageKey, String className, String fieldName, String displayName,
                         PoLocator locator, String declaredAt, List<String> expectedStates) {
        return register(pageKey, className, fieldName, displayName, locator, declaredAt, expectedStates, null);
    }

    private int register(PageKey pageKey, String className, String fieldName, String displayName,
                         PoLocator locator, String declaredAt, List<String> expectedStates, String suggestedTestId) {
        String declaredIn = className + "#" + fieldName;
        Selector   selector = locator != null ? locator.toSelector() : Selector.ofFieldName(fieldName);
        ElementKey key      = new ElementKey(pageKey, selector);
        inventory.merge(DiscoveredElement.builder(pageKey, selector, Origin.PAGE_OBJECT)
                .displayName(displayName)
                .declaredIn(declaredIn)
                .selectorResolution(locator != null ? "static" : "dynamic")
                .locator(locator)
                .declaredAt(declaredAt)
                .expectedStates(expectedStates)
                .suggestedTestId(suggestedTestId)
                .build(), Origin.PAGE_OBJECT);
        registry.register(new PageObjectElement(key, locator, declaredIn, displayName));
        if (locator == null) {
            LOG.debug("[UiCoverage] Dynamic selector in {} — using field name fallback.", declaredIn);
        }
        return 1;
    }

    // ── reflection fallback (base classes without sources) ────────────────────

    private int processReflectively(String qualifiedName, PageKey pageKey, int depth) {
        Class<?> cls = load(qualifiedName);
        if (cls == null) {
            LOG.debug("[UiCoverage] Superclass {} has no sources and is not on the classpath.", qualifiedName);
            return 0;
        }
        int count = 0;
        for (Class<?> c = cls; c != null && c != Object.class && depth <= maxInheritanceDepth;
             c = followInheritance ? c.getSuperclass() : null, depth++) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                String type = f.getType().getSimpleName();
                if (!SELENIDE_ELEMENT_TYPES.contains(type)) continue;
                UiElement ui = f.getAnnotation(UiElement.class);
                if (ui != null && ui.ignore()) continue;
                String display = ui != null && !ui.name().isBlank() ? ui.name() : f.getName();
                PoLocator locator = findBy(f, type.equals("ElementsCollection")).orElse(null);
                count += register(pageKey, c.getSimpleName(), f.getName(), display, locator, null,
                        ui != null ? List.of(ui.states()) : List.of());
            }
        }
        return count;
    }

    private static Optional<PoLocator> findBy(java.lang.reflect.Field f, boolean collection) {
        org.openqa.selenium.support.FindBy fb = f.getAnnotation(org.openqa.selenium.support.FindBy.class);
        if (fb == null) return Optional.empty();
        Map<String, String> attrs = new HashMap<>();
        putIfSet(attrs, "css", fb.css());
        putIfSet(attrs, "id", fb.id());
        putIfSet(attrs, "xpath", fb.xpath());
        putIfSet(attrs, "name", fb.name());
        putIfSet(attrs, "className", fb.className());
        putIfSet(attrs, "tagName", fb.tagName());
        putIfSet(attrs, "linkText", fb.linkText());
        putIfSet(attrs, "partialLinkText", fb.partialLinkText());
        if (!fb.using().isEmpty()) {
            String key = switch (fb.how()) {
                case CSS -> "css";
                case ID, ID_OR_NAME -> "id";
                case XPATH -> "xpath";
                case NAME -> "name";
                case CLASS_NAME -> "className";
                case TAG_NAME -> "tagName";
                case LINK_TEXT -> "linkText";
                case PARTIAL_LINK_TEXT -> "partialLinkText";
                default -> null;
            };
            if (key != null) attrs.putIfAbsent(key, fb.using());
        }
        return SelenideLocatorParser.fromFindBy(attrs, collection);
    }

    private static void putIfSet(Map<String, String> m, String key, String value) {
        if (value != null && !value.isEmpty()) m.put(key, value);
    }

    /** Superclass name → qualified name using the child's imports and package. */
    private static String resolveQualifiedName(String name, CompilationUnit cu) {
        if (name.contains(".")) return name;
        for (var imp : cu.getImports()) {
            if (!imp.isStatic() && !imp.isAsterisk() && imp.getNameAsString().endsWith("." + name)) {
                return imp.getNameAsString();
            }
        }
        for (var imp : cu.getImports()) {
            if (!imp.isStatic() && imp.isAsterisk() && load(imp.getNameAsString() + "." + name) != null) {
                return imp.getNameAsString() + "." + name;
            }
        }
        return cu.getPackageDeclaration().map(p -> p.getNameAsString() + ".").orElse("") + name;
    }

    private static Class<?> load(String qualifiedName) {
        for (ClassLoader cl : new ClassLoader[]{Thread.currentThread().getContextClassLoader(),
                JavaParserPageObjectScanner.class.getClassLoader()}) {
            if (cl == null) continue;
            try {
                return Class.forName(qualifiedName, false, cl);
            } catch (ClassNotFoundException | LinkageError ignored) {
                // try the next loader
            }
        }
        return null;
    }

    /** Path relative to the working directory when possible (stable across machines). */
    private static String displayPath(Path file) {
        Path abs = file.toAbsolutePath().normalize();
        Path cwd = Path.of("").toAbsolutePath();
        Path shown = abs.startsWith(cwd) ? cwd.relativize(abs) : abs;
        return shown.toString().replace('\\', '/');
    }

    private static boolean hasSelenideFields(ClassOrInterfaceDeclaration cls) {
        return cls.getFields().stream()
                .anyMatch(f -> SELENIDE_ELEMENT_TYPES.contains(f.getElementType().asString()));
    }

    // ── PageKey resolution ────────────────────────────────────────────────────

    private PageKey resolvePageKey(ClassOrInterfaceDeclaration cls, CompilationUnit cu) {
        String qualifiedName = qualifiedClassName(cls, cu);
        String simpleName    = cls.getNameAsString();

        // 1. Config override
        String override = pageOverrides.get(qualifiedName);
        if (override == null) override = pageOverrides.get(simpleName);
        if (override != null) return urlNormalizer.normalizeTemplate(override);

        // 2. @Page annotation
        var pageAnn = cls.getAnnotationByClass(Page.class);
        if (pageAnn.isPresent()) {
            String url = extractAnnotationStringValue(pageAnn.get(), "url");
            if (url != null) return urlNormalizer.normalizeTemplate(url);
        }

        // 3. @Fragment -> __global__
        if (cls.getAnnotationByClass(Fragment.class).isPresent()) {
            return PageKey.GLOBAL;
        }

        // 4. No mapping — skip with optional warning
        return null;
    }

    // ── @FindBy ───────────────────────────────────────────────────────────────

    private static Map<String, String> findByAttributes(FieldDeclaration field) {
        Map<String, String> out = new HashMap<>();
        for (var ann : field.getAnnotations()) {
            if (!ann.getNameAsString().equals("FindBy")) continue;
            for (String member : List.of("css", "id", "xpath", "name", "className", "tagName",
                                         "linkText", "partialLinkText")) {
                String v = extractAnnotationStringValue(ann, member);
                if (v != null) out.put(member, v);
            }
        }
        return out;
    }

    // ── display name ─────────────────────────────────────────────────────────

    /** {@code @UiElement(states = {"disabled", "enabled"})} or {@code states = "disabled"}. */
    private static List<String> expectedStates(NodeWithAnnotations<?> field) {
        for (var ann : field.getAnnotations()) {
            if (!ann.getNameAsString().equals("UiElement") || !(ann instanceof NormalAnnotationExpr n)) continue;
            for (var pair : n.getPairs()) {
                if (!pair.getNameAsString().equals("states")) continue;
                Expression v = pair.getValue();
                if (v instanceof StringLiteralExpr s) return List.of(s.asString());
                if (v instanceof ArrayInitializerExpr arr) {
                    return arr.getValues().stream().filter(StringLiteralExpr.class::isInstance)
                            .map(x -> ((StringLiteralExpr) x).asString()).toList();
                }
            }
        }
        return List.of();
    }

    private static String suggestedTestId(NodeWithAnnotations<?> node) {
        for (var ann : node.getAnnotations()) {
            if (ann.getNameAsString().equals("UiElement")) {
                String v = extractAnnotationStringValue(ann, "suggestedTestId");
                if (v != null && !v.isBlank()) return v;
            }
        }
        return null;
    }

    private String resolveDisplayName(NodeWithAnnotations<?> field, String fieldName) {
        // @UiElement(name="...")
        for (var ann : field.getAnnotations()) {
            if (ann.getNameAsString().equals("UiElement")) {
                String name = extractAnnotationStringValue(ann, "name");
                if (name != null && !name.isBlank()) return name;
            }
            // Selenide's @Name
            if (ann.getNameAsString().equals("Name")) {
                String val = extractAnnotationStringValue(ann, "value");
                if (val != null && !val.isBlank()) return val;
            }
        }
        return fieldName;
    }

    private boolean hasIgnore(NodeWithAnnotations<?> field) {
        for (var ann : field.getAnnotations()) {
            if (ann.getNameAsString().equals("UiElement")) {
                if (ann instanceof SingleMemberAnnotationExpr s) {
                    // @UiElement("name") — no ignore
                    return false;
                }
                if (ann instanceof NormalAnnotationExpr n) {
                    for (var pair : n.getPairs()) {
                        if ("ignore".equals(pair.getNameAsString())) {
                            return "true".equals(pair.getValue().toString());
                        }
                    }
                }
            }
        }
        return false;
    }

    // ── annotation helpers ────────────────────────────────────────────────────

    /** {@code aliases = "/a"} or {@code aliases = {"/a", "/b"}} — all values of the member. */
    private static List<String> extractAnnotationStringValues(AnnotationExpr ann, String memberName) {
        if (!(ann instanceof NormalAnnotationExpr n)) return List.of();
        for (var pair : n.getPairs()) {
            if (!memberName.equals(pair.getNameAsString())) continue;
            Expression v = pair.getValue();
            if (v instanceof StringLiteralExpr str) return str.asString().isBlank() ? List.of() : List.of(str.asString());
            if (v instanceof ArrayInitializerExpr arr) {
                return arr.getValues().stream().filter(StringLiteralExpr.class::isInstance)
                        .map(x -> ((StringLiteralExpr) x).asString()).filter(s -> !s.isBlank()).toList();
            }
        }
        return List.of();
    }

    private static String extractAnnotationStringValue(AnnotationExpr ann, String memberName) {        if (ann instanceof SingleMemberAnnotationExpr s) {
            if ("value".equals(memberName) || "url".equals(memberName)) {
                Expression v = s.getMemberValue();
                if (v instanceof StringLiteralExpr str) return str.asString();
            }
            return null;
        }
        if (ann instanceof NormalAnnotationExpr n) {
            for (var pair : n.getPairs()) {
                if (memberName.equals(pair.getNameAsString())) {
                    Expression v = pair.getValue();
                    if (v instanceof StringLiteralExpr str) return str.asString();
                }
            }
        }
        return null;
    }

    // ── file lookup for superclasses ──────────────────────────────────────────

    private Path findClassFile(String simpleOrQualifiedName) {
        String relative = simpleOrQualifiedName.replace('.', '/') + ".java";
        for (Path root : sourceRoots) {
            // try qualified path
            Path candidate = root.resolve(relative);
            if (Files.exists(candidate)) return candidate;
            // search within base packages
            for (String pkg : basePackages) {
                Path dir = root.resolve(pkg.replace('.', '/'));
                Path candidate2 = dir.resolve(
                        simpleOrQualifiedName.contains(".")
                                ? relative
                                : simpleOrQualifiedName + ".java");
                if (Files.exists(candidate2)) return candidate2;
            }
        }
        return null;
    }

    private static String qualifiedClassName(ClassOrInterfaceDeclaration cls, CompilationUnit cu) {
        String pkg = cu.getPackageDeclaration()
                .map(pd -> pd.getNameAsString() + ".")
                .orElse("");
        return pkg + cls.getNameAsString();
    }
}
