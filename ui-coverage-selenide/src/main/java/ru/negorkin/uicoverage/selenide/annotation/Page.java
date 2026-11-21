package ru.negorkin.uicoverage.selenide.annotation;

import java.lang.annotation.*;

/**
 * Marks a PageObject class and binds it to a URL template for coverage tracking.
 *
 * <pre>{@code
 * @Page(url = "/orders/{id}")
 * public class OrderPage extends BasePage { ... }
 * }</pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Documented
public @interface Page {
    /** URL template, e.g. {@code "/orders/{id}"}. */
    String url();
    /** Optional URL aliases for the same page (e.g. legacy routes). */
    String[] aliases() default {};
}
