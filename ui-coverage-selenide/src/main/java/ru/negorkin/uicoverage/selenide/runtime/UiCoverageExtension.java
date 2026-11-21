package ru.negorkin.uicoverage.selenide.runtime;

/**
 * Plug-in point for optional modules, discovered with {@link java.util.ServiceLoader}
 * ({@code META-INF/services/ru.negorkin.uicoverage.selenide.runtime.UiCoverageExtension}).
 *
 * <p>Called once when a {@link UiCoverage} is created; an extension typically reads
 * {@link UiCoverage#config()} and adds WebDriver / run-finished listeners or attachments.</p>
 */
public interface UiCoverageExtension {

    void contribute(UiCoverage coverage);
}
