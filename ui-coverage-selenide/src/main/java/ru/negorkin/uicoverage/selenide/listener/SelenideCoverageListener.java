package ru.negorkin.uicoverage.selenide.listener;

import com.codeborne.selenide.logevents.LogEvent;
import com.codeborne.selenide.logevents.LogEventListener;
import com.codeborne.selenide.logevents.SelenideLogger;

/**
 * Feeds Selenide command boundaries into {@link SelenideCommandContext}.
 *
 * <p>Selenide keeps log listeners per thread, so {@link #register()} must be called on every
 * thread that runs tests (the TestNG listener does it on suite and test start).</p>
 */
public final class SelenideCoverageListener implements LogEventListener {

    public static final String NAME = "ui-coverage";

    private static final SelenideCoverageListener INSTANCE = new SelenideCoverageListener();

    private SelenideCoverageListener() {}

    /** Register for the current thread (idempotent). */
    public static void register() {
        SelenideLogger.addListener(NAME, INSTANCE);
    }

    @Override
    public void beforeEvent(LogEvent event) {
        SelenideCommandContext.begin(event, event.getSubject());
    }

    @Override
    public void afterEvent(LogEvent event) {
        SelenideCommandContext.end(event);
    }
}
