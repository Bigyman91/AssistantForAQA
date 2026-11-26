package ru.negorkin.uicoverage.inspector;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.WebDriver;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.fixtures.LocalSite;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An SPA keeps one document across routes, so the observer outlives the route: elements must go to the
 * page they appeared on, even when they are collected after the app has moved on to another route.
 */
public class SpaAttributionTest {

    private LocalSite site;

    @BeforeClass
    public void start() {
        site = LocalSite.start();
        Configuration.browser = "chrome";
        Configuration.headless = true;
    }

    @AfterClass(alwaysRun = true)
    public void stop() {
        Selenide.closeWebDriver();
        site.close();
    }

    private static List<String> names(PageInspection page) {
        return page.elements().stream().map(e -> e.attr("name").isEmpty() ? e.label() : e.attr("name")).toList();
    }

    @Test
    public void elementsDrainedAfterTheRouteChangedBackStayOnTheirPage() {
        UiInspector inspector = UiInspector.standalone();
        Selenide.open(site.baseUrl() + "/spa.html");
        WebDriver driver = WebDriverRunner.getWebDriver();
        inspector.capture(driver);

        // the app goes to /register and, before the next WebDriver command (no drain in between),
        // back home — e.g. a successful sign-up redirecting to the feed after the API answered
        Selenide.executeJavaScript("document.getElementById('nav-register').click();"
                + "setTimeout(function () { document.getElementById('nav-home').click(); }, 50);");
        Selenide.Wait().until(d -> d.getCurrentUrl().endsWith("/spa.html")
                && Boolean.TRUE.equals(Selenide.executeJavaScript("return !document.querySelector('input[name=username]')")));
        inspector.drain(driver);

        PageInspection home = inspector.page("/spa.html").orElseThrow();
        PageInspection register = inspector.page("/spa.html/register").orElseThrow();
        assertThat(names(home)).doesNotContain("username", "email", "Sign up");
        assertThat(names(register)).contains("username", "email", "Sign up");
        assertThat(register.urls()).containsExactly(site.baseUrl() + "/spa.html/register");
    }

    @Test
    public void routeChangeNoticedByTheNextCommandCapturesTheNewPage() {
        UiInspector inspector = UiInspector.standalone();
        Selenide.open(site.baseUrl() + "/spa.html");
        WebDriver driver = WebDriverRunner.getWebDriver();
        inspector.capture(driver);

        Selenide.$("#nav-register").click();
        inspector.drain(driver);    // what the passive listener does after a click

        assertThat(names(inspector.page("/spa.html/register").orElseThrow())).contains("username", "Sign up");
        assertThat(names(inspector.page("/spa.html").orElseThrow())).contains("Global feed").doesNotContain("username");
    }
}
