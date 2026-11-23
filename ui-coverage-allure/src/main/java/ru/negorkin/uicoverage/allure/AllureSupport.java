package ru.negorkin.uicoverage.allure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Whether a supported Allure (2.x lifecycle API) is on the classpath. Checked by reflection, so
 * classes of this module can be loaded safely without Allure or with Allure 3.x (whose lifecycle
 * API changed) — the integration then switches itself off with one log line.
 */
final class AllureSupport {

    private static final Logger LOG = LoggerFactory.getLogger(AllureSupport.class);

    private static volatile Boolean available;

    private AllureSupport() {}

    static boolean available() {
        Boolean a = available;
        if (a == null) {
            a = detect();
            available = a;
        }
        return a;
    }

    private static boolean detect() {
        try {
            Class<?> lifecycle = Class.forName("io.qameta.allure.AllureLifecycle");
            Class<?> result = Class.forName("io.qameta.allure.model.TestResult");
            lifecycle.getMethod("scheduleTestCase", result);
            lifecycle.getMethod("writeAttachment", String.class, java.io.InputStream.class);
            return true;
        } catch (ClassNotFoundException e) {
            return false;   // no Allure at all — nothing to say
        } catch (NoSuchMethodException e) {
            LOG.warn("[UiCoverage] Allure on the classpath has an unsupported lifecycle API (Allure 3.x?) — "
                    + "UI coverage is not attached to Allure. Supported: Allure Java 2.x.");
            return false;
        }
    }
}
