package ru.negorkin.uicoverage.allure;

import io.qameta.allure.Allure;
import io.qameta.allure.listener.TestLifecycleListener;
import io.qameta.allure.model.Attachment;
import io.qameta.allure.model.TestResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Adds a "UI coverage" attachment — pages opened and elements touched — to every Allure test result.
 * Registered with Allure through {@code META-INF/services/io.qameta.allure.listener.TestLifecycleListener}
 * (works with allure-testng, allure-junit5, ...). Order relative to other listeners does not matter:
 * the attachment is computed from the coverage inventory and added straight to the result.
 */
public class AllureTestCoverageListener implements TestLifecycleListener {

    private static final Logger LOG = LoggerFactory.getLogger(AllureTestCoverageListener.class);

    static final String ATTACHMENT = "UI coverage";

    @Override
    public void beforeTestStop(TestResult result) {
        if (!AllureSupport.available()) return;
        UiCoverage coverage = UiCoverage.current().orElse(null);
        if (coverage == null || !coverage.config().allure.perTest) return;
        try {
            String html = CoverageHtml.forTest(coverage.inventory(), testId(result.getFullName()));
            if (html == null) return;
            String source = UUID.randomUUID() + "-attachment.html";
            Allure.getLifecycle().writeAttachment(source, new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
            result.getAttachments().add(new Attachment().setName(ATTACHMENT).setType("text/html").setSource(source));
        } catch (RuntimeException | LinkageError e) {
            LOG.debug("[UiCoverage] No Allure attachment for {}: {}", result.getFullName(), e.toString());
        }
    }

    /**
     * Allure full name {@code com.x.CatalogTest.search} → coverage test id {@code com.x.CatalogTest#search}
     * (both TestNG and JUnit 5 adapters use {@code class.method}).
     */
    static String testId(String fullName) {
        if (fullName == null) return "";
        int dot = fullName.lastIndexOf('.');
        return dot < 0 ? fullName : fullName.substring(0, dot) + "#" + fullName.substring(dot + 1);
    }
}
