package ru.negorkin.uicoverage.selenide.pageobject;

import com.github.javaparser.ast.expr.*;
import ru.negorkin.uicoverage.core.model.PoLocator;
import ru.negorkin.uicoverage.core.model.PoLocator.Step;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Turns a Selenide field initializer (JavaParser AST) into a {@link PoLocator}.
 *
 * <p>Supported:</p>
 * <ul>
 *   <li>{@code $("css")}, {@code $$("css")}, {@code $x("xpath")}, {@code $$x("xpath")},
 *       {@code element(..)}, {@code elements(..)}, {@code Selenide.$(..)}</li>
 *   <li>chains: {@code .$()}, {@code .$$()}, {@code .find()}, {@code .findAll()}, {@code .$x()}, {@code .$$x()}</li>
 *   <li>indexes: {@code .first()}, {@code .last()}, {@code .get(n)}; {@code .as("alias")} is ignored</li>
 *   <li>{@code By}-helpers: {@code byText}, {@code withText}, {@code byTagAndText}, {@code withTagAndText},
 *       {@code byAttribute}, {@code byId}, {@code byName}, {@code byClassName}, {@code byCssSelector},
 *       {@code byXpath}, {@code byTitle}, {@code byValue}, {@code byTagName}, {@code byLinkText},
 *       {@code byPartialLinkText}, and {@code By.id/name/className/cssSelector/xpath/tagName/linkText/partialLinkText}</li>
 * </ul>
 * Anything else (constants, concatenation, method parameters) is "dynamic" → {@link Optional#empty()}.
 */
public final class SelenideLocatorParser {

    private static final Set<String> SINGLE      = Set.of("$", "element", "find");
    private static final Set<String> MULTI       = Set.of("$$", "elements", "findAll");
    private static final Set<String> TOP_LEVEL   = Set.of("$", "$$", "$x", "$$x", "element", "elements");
    private static final Set<String> SELENIDE_SCOPES = Set.of("Selenide", "com.codeborne.selenide.Selenide");

    private SelenideLocatorParser() {}

    public static Optional<PoLocator> parse(Expression expr) {
        return Optional.ofNullable(parseChain(unwrap(expr)));
    }

    // ── chains ───────────────────────────────────────────────────────────────

    private static PoLocator parseChain(Expression expr) {
        if (!(expr instanceof MethodCallExpr mc)) return null;
        String name = mc.getNameAsString();
        Optional<Expression> scope = mc.getScope();

        boolean topLevel = scope.isEmpty() || SELENIDE_SCOPES.contains(scope.get().toString());
        if (topLevel) {
            if (!TOP_LEVEL.contains(name) || mc.getArguments().isEmpty()) return null;
            Step step = stepFor(name, mc.getArgument(0));
            return step == null ? null : PoLocator.of(step);
        }

        PoLocator base = parseChain(unwrap(scope.get()));
        if (base == null) return null;

        switch (name) {
            case "as":    return base;
            case "first": return base.then(Step.index(0));
            case "last":  return base.then(Step.index(-1));
            case "get": {
                if (mc.getArguments().size() != 1) return null;
                Integer idx = intLiteral(mc.getArgument(0));
                return idx == null ? null : base.then(Step.index(idx));
            }
            default: {
                if (mc.getArguments().isEmpty()) return null;
                Step step = stepFor(name, mc.getArgument(0));
                return step == null ? null : base.then(step);
            }
        }
    }

    private static Step stepFor(String method, Expression arg) {
        boolean first;
        boolean xpathMethod = false;
        switch (method) {
            case "$x"  -> { first = true;  xpathMethod = true; }
            case "$$x" -> { first = false; xpathMethod = true; }
            default -> {
                if (SINGLE.contains(method)) first = true;
                else if (MULTI.contains(method)) first = false;
                else return null;
            }
        }
        arg = unwrap(arg);

        String literal = stringLiteral(arg);
        if (literal != null) {
            return xpathMethod || looksLikeXPath(literal) ? Step.xpath(literal, first) : Step.css(literal, first);
        }
        if (xpathMethod) return null;
        if (arg instanceof MethodCallExpr by) return byStep(by, first);
        return null;
    }

    // ── By-helpers ───────────────────────────────────────────────────────────

    private static Step byStep(MethodCallExpr by, boolean first) {
        String scope = by.getScope().map(Expression::toString).orElse("");
        if (!scope.isEmpty() && !scope.equals("Selectors") && !scope.endsWith(".Selectors")
                && !scope.equals("By") && !scope.endsWith(".By")) {
            return null;
        }
        List<String> args = by.getArguments().stream().map(a -> stringLiteral(unwrap(a))).toList();
        if (args.isEmpty() || args.contains(null)) return null;
        String a0 = args.get(0);
        String a1 = args.size() > 1 ? args.get(1) : null;

        return switch (by.getNameAsString()) {
            case "byText"            -> Step.xpath(".//*[text()[normalize-space(.)=" + xlit(a0) + "]]", first);
            case "withText"          -> Step.xpath(".//*[text()[contains(normalize-space(.), " + xlit(a0) + ")]]", first);
            case "byTagAndText"      -> a1 == null ? null
                    : Step.xpath(".//" + a0 + "[text()[normalize-space(.)=" + xlit(a1) + "]]", first);
            case "withTagAndText"    -> a1 == null ? null
                    : Step.xpath(".//" + a0 + "[text()[contains(normalize-space(.), " + xlit(a1) + ")]]", first);
            case "byAttribute"       -> a1 == null ? null : Step.css("[" + a0 + "=" + cssStr(a1) + "]", first);
            case "byId", "id"        -> Step.css(idSelector(a0), first);
            case "byName", "name"    -> Step.css("[name=" + cssStr(a0) + "]", first);
            case "byClassName", "className" -> Step.css("." + a0, first);
            case "byCssSelector", "cssSelector" -> Step.css(a0, first);
            case "byXpath", "xpath"  -> Step.xpath(a0, first);
            case "byTitle"           -> Step.css("[title=" + cssStr(a0) + "]", first);
            case "byValue"           -> Step.css("[value=" + cssStr(a0) + "]", first);
            case "byTagName", "tagName" -> Step.css(a0, first);
            case "byLinkText", "linkText" -> Step.xpath(".//a[normalize-space(.)=" + xlit(a0) + "]", first);
            case "byPartialLinkText", "partialLinkText" ->
                    Step.xpath(".//a[contains(normalize-space(.), " + xlit(a0) + ")]", first);
            case "shadowCss"         -> args.size() < 2 ? null
                    : Step.shadowCss(args.subList(1, args.size()), a0, first);
            case "shadowDeepCss"     -> Step.shadowDeep(a0, first);
            default -> null;
        };
    }

    /** {@code @FindBy(css|id|xpath|name|className|tagName|linkText|partialLinkText)}. */
    public static Optional<PoLocator> fromFindBy(java.util.Map<String, String> attrs, boolean collection) {
        boolean first = !collection;
        String v;
        if ((v = attrs.get("css")) != null)             return Optional.of(PoLocator.of(Step.css(v, first)));
        if ((v = attrs.get("id")) != null)              return Optional.of(PoLocator.of(Step.css(idSelector(v), first)));
        if ((v = attrs.get("xpath")) != null)           return Optional.of(PoLocator.of(Step.xpath(v, first)));
        if ((v = attrs.get("name")) != null)            return Optional.of(PoLocator.of(Step.css("[name=" + cssStr(v) + "]", first)));
        if ((v = attrs.get("className")) != null)       return Optional.of(PoLocator.of(Step.css("." + v, first)));
        if ((v = attrs.get("tagName")) != null)         return Optional.of(PoLocator.of(Step.css(v, first)));
        if ((v = attrs.get("linkText")) != null)
            return Optional.of(PoLocator.of(Step.xpath(".//a[normalize-space(.)=" + xlit(v) + "]", first)));
        if ((v = attrs.get("partialLinkText")) != null)
            return Optional.of(PoLocator.of(Step.xpath(".//a[contains(normalize-space(.), " + xlit(v) + ")]", first)));
        return Optional.empty();
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private static Expression unwrap(Expression e) {
        while (e instanceof EnclosedExpr en) e = en.getInner();
        while (e instanceof CastExpr c) e = c.getExpression();
        return e;
    }

    private static String stringLiteral(Expression e) {
        if (e instanceof StringLiteralExpr s) return s.asString();
        if (e instanceof TextBlockLiteralExpr t) return t.asString();
        return null;
    }

    private static Integer intLiteral(Expression e) {
        if (e instanceof IntegerLiteralExpr i) return i.asNumber().intValue();
        if (e instanceof UnaryExpr u && u.getOperator() == UnaryExpr.Operator.MINUS
                && u.getExpression() instanceof IntegerLiteralExpr i) {
            return -i.asNumber().intValue();
        }
        return null;
    }

    private static boolean looksLikeXPath(String s) {
        return s.startsWith("/") || s.startsWith("(/") || s.startsWith("./");
    }

    private static String idSelector(String id) {
        return id.matches("[A-Za-z_][\\w-]*") ? "#" + id : "[id=" + cssStr(id) + "]";
    }

    static String cssStr(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** XPath string literal; concat() when both quote kinds are present. */
    static String xlit(String s) {
        if (!s.contains("'")) return "'" + s + "'";
        if (!s.contains("\"")) return "\"" + s + "\"";
        return "concat('" + String.join("', \"'\", '", s.split("'", -1)) + "')";
    }
}
