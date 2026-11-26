package ru.negorkin.uicoverage.selenide.annotation;

import java.lang.annotation.*;

/**
 * Field-level annotation for tuning how a {@code SelenideElement} or
 * {@code ElementsCollection} field is recorded in the coverage inventory.
 *
 * <pre>{@code
 * @UiElement(name = "Submit order button")
 * private SelenideElement submitButton = $("[data-testid=submit-order]");
 *
 * @UiElement(ignore = true)
 * private SelenideElement debugPanel = $(".debug");
 * }</pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
@Documented
public @interface UiElement {
    /** Human-readable display name shown in the report. Defaults to field name when blank. */
    String name() default "";
    /** When {@code true} the field is excluded from the inventory entirely. */
    boolean ignore() default false;
    /**
     * States the tests are expected to see the element in; the report lists those never observed.
     * Vocabulary: {@code enabled, disabled, readonly, checked, unchecked, expanded, collapsed,
     * empty, filled, invalid, hidden}.
     */
    String[] states() default {};
    /**
     * The element has no stable locator and no parent block to anchor it: the data-testid the developers are
     * asked to add (filled in by the inspector). Listed in the report as a data-testid candidate until the
     * locator uses it.
     */
    String suggestedTestId() default "";
}
