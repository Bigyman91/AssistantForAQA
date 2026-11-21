package ru.negorkin.uicoverage.starter;

import org.springframework.context.ApplicationContext;

/**
 * Shared holder for the Spring {@link ApplicationContext}.
 * Set by {@link UiCoverageAutoConfiguration} at startup so that the TestNG listener
 * (which runs outside the Spring lifecycle) can retrieve coverage beans.
 */
public final class UiCoverageApplicationContextHolder {

    private static volatile ApplicationContext context;

    private UiCoverageApplicationContextHolder() {}

    public static void setContext(ApplicationContext ctx) {
        context = ctx;
    }

    public static ApplicationContext getContext() {
        return context;
    }
}
