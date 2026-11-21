package ru.negorkin.uicoverage.selenide.lifecycle;

/**
 * Called once when the test run (suite) finishes, after the coverage report is written.
 * Spring beans implementing it are invoked by the TestNG listener — this is how optional
 * modules (e.g. the inspector) flush their output without the core knowing about them.
 */
public interface RunFinishedListener {

    void onRunFinished();
}
