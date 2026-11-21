package ru.negorkin.uicoverage.selenide.annotation;

import java.lang.annotation.*;

/**
 * Marks a class as a reusable UI component (e.g. a header, sidebar, modal).
 * Its elements are placed under the synthetic page key {@code __global__} and
 * merged with any page on which the DOM scanner observes them.
 *
 * <pre>{@code
 * @Fragment(of = "header")
 * public class HeaderFragment {
 *     private SelenideElement logoLink = $("a.logo");
 * }
 * }</pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Documented
public @interface Fragment {
    /** Descriptive name for the fragment (used as a label in the report). */
    String of() default "";
}
