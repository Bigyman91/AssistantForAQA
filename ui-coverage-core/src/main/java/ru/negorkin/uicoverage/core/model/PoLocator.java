package ru.negorkin.uicoverage.core.model;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * How a PageObject field finds its element(s), as a chain of steps evaluated in the browser.
 *
 * <p>Mirrors Selenide semantics:</p>
 * <ul>
 *   <li>{@code $(".form").$("button")} → [css ".form" first, css "button" first]</li>
 *   <li>{@code $$(".item")} → [css ".item" all]</li>
 *   <li>{@code $$(".item").get(2)} → [css ".item" all, index 2]</li>
 *   <li>{@code $(byText("Save"))} → [xpath ".//*[text()[normalize-space(.)='Save']]" first]</li>
 * </ul>
 */
public record PoLocator(List<Step> steps) {

    /**
     * CSS / XPATH selector; INDEX into previous matches; SHADOW_CSS — Selenide {@code shadowCss(target, hosts...)},
     * value {@code host1 >>> host2 >>> target}; SHADOW_DEEP — {@code shadowDeepCss(target)} across all shadow roots.
     */
    public enum Kind { CSS, XPATH, INDEX, SHADOW_CSS, SHADOW_DEEP }

    /** Separator between shadow hosts and the target in a SHADOW_CSS step. */
    public static final String SHADOW_SEPARATOR = " >>> ";

    /**
     * One step.
     *
     * @param kind      CSS / XPATH selector, or INDEX into the previous step's matches
     * @param value     selector, or the index (negative counts from the end: -1 = last)
     * @param firstOnly Selenide {@code $}/{@code find} semantics: take only the first match
     */
    public record Step(Kind kind, String value, boolean firstOnly) {
        public Step {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(value, "value");
        }

        public static Step css(String css, boolean firstOnly)     { return new Step(Kind.CSS, css, firstOnly); }
        public static Step xpath(String xpath, boolean firstOnly) { return new Step(Kind.XPATH, xpath, firstOnly); }
        public static Step index(int index)                       { return new Step(Kind.INDEX, Integer.toString(index), false); }
        public static Step shadowCss(List<String> hosts, String target, boolean firstOnly) {
            var parts = new java.util.ArrayList<>(hosts);
            parts.add(target);
            return new Step(Kind.SHADOW_CSS, String.join(SHADOW_SEPARATOR, parts), firstOnly);
        }
        public static Step shadowDeep(String target, boolean firstOnly) { return new Step(Kind.SHADOW_DEEP, target, firstOnly); }

        String display() {
            return switch (kind) {
                case INDEX -> "[" + value + "]";
                case SHADOW_CSS -> "shadow(" + value + ")";
                case SHADOW_DEEP -> "deep(" + value + ")";
                default -> value;
            };
        }
    }

    public PoLocator {
        steps = List.copyOf(steps);
        if (steps.isEmpty()) throw new IllegalArgumentException("locator needs at least one step");
    }

    public static PoLocator of(Step... steps) {
        return new PoLocator(List.of(steps));
    }

    /** Append a step (used while walking a Selenide call chain). */
    public PoLocator then(Step step) {
        var list = new java.util.ArrayList<>(steps);
        list.add(step);
        return new PoLocator(list);
    }

    /** True when the chain yields a collection ({@code $$}) rather than a single element. */
    public boolean isCollection() {
        Step last = steps.get(steps.size() - 1);
        return last.kind() != Kind.INDEX && !last.firstOnly();
    }

    public boolean isSingleStep() {
        return steps.size() == 1;
    }

    /** Readable form for reports: {@code .form >> button}, {@code .item >> [2]}. */
    public String display() {
        return steps.stream().map(Step::display).collect(Collectors.joining(" >> "));
    }

    /** Selector used as the inventory identity for this locator. */
    public Selector toSelector() {
        boolean plain = isSingleStep() && (steps.get(0).kind() == Kind.CSS || steps.get(0).kind() == Kind.XPATH);
        return Selector.fromString(plain ? steps.get(0).value() : display());
    }

    @Override
    public String toString() {
        return display();
    }
}
