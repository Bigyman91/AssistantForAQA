package ru.negorkin.uicoverage.selenide.pageobject;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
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

    // ── public API ────────────────────────────────────────────────────────────

    public int scan() {
        List<Path> javaFiles = collectJavaFiles();
        int count = 0;
        for (Path file : javaFiles) {
            count += processFile(file);
        }
        LOG.info(String.format("[UiCoverage] PageObject scan: %d elements added from %d files.",
                count, javaFiles.size()));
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
        if (pageKey == null) return 0;  // neither @Page nor @Fragment — skip

        return processClassWithKey(cls, cu, pageKey, depth);
    }

    /**
     * Process a class using an already-resolved {@code pageKey}.
     * Used when traversing superclasses that don't carry their own {@code @Page}.
     */
    private int processClassWithKey(ClassOrInterfaceDeclaration cls,
                                    CompilationUnit cu,
                                    PageKey pageKey,
                                    int depth) {
        if (depth > maxInheritanceDepth) return 0;

        int count = 0;

        // process fields declared in this class
        for (FieldDeclaration field : cls.getFields()) {
            count += processField(field, pageKey, cls.getNameAsString(), cu);
        }

        // follow superclass if present and followInheritance is on
        if (followInheritance && !cls.getExtendedTypes().isEmpty()) {
            ClassOrInterfaceType superType = cls.getExtendedTypes().get(0);
            String superName = superType.getNameAsString();
            Path superFile = findClassFile(superName);
            if (superFile != null) {
                try {
                    CompilationUnit superCu = StaticJavaParser.parse(superFile);
                    for (ClassOrInterfaceDeclaration superCls
                            : superCu.findAll(ClassOrInterfaceDeclaration.class)) {
                        if (superCls.getNameAsString().equals(superName)) {
                            // pass inherited pageKey — superclass may not have @Page
                            count += processClassWithKey(superCls, superCu, pageKey, depth + 1);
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
                              CompilationUnit cu) {
        // check @UiElement(ignore=true)
        if (hasIgnore(field)) return 0;

        // must be SelenideElement or ElementsCollection
        String typeName = field.getElementType().asString();
        if (!SELENIDE_ELEMENT_TYPES.contains(typeName)) return 0;

        boolean collection = "ElementsCollection".equals(typeName);
        int count = 0;
        for (VariableDeclarator var : field.getVariables()) {
            String fieldName   = var.getNameAsString();
            String displayName = resolveDisplayName(field, fieldName);
            String declaredIn  = className + "#" + fieldName;

            PoLocator locator = var.getInitializer()
                    .flatMap(SelenideLocatorParser::parse)
                    .or(() -> SelenideLocatorParser.fromFindBy(findByAttributes(field), collection))
                    .orElse(null);
            String resolution = locator != null ? "static" : "dynamic";

            Selector   selector = locator != null ? locator.toSelector() : Selector.ofFieldName(fieldName);
            ElementKey key      = new ElementKey(pageKey, selector);

            DiscoveredElement el = DiscoveredElement.builder(pageKey, selector, Origin.PAGE_OBJECT)
                    .displayName(displayName)
                    .declaredIn(declaredIn)
                    .selectorResolution(resolution)
                    .locator(locator)
                    .build();
            inventory.merge(el, Origin.PAGE_OBJECT);
            registry.register(new PageObjectElement(key, locator, declaredIn, displayName));
            count++;

            if (locator == null) {
                LOG.debug("[UiCoverage] Dynamic selector in {} — using field name fallback.", declaredIn);
            }
        }
        return count;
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

    private String resolveDisplayName(FieldDeclaration field, String fieldName) {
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

    private boolean hasIgnore(FieldDeclaration field) {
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

    private static String extractAnnotationStringValue(AnnotationExpr ann, String memberName) {
        if (ann instanceof SingleMemberAnnotationExpr s) {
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
