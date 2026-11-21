package ru.negorkin.uicoverage.selenide.listener;

import org.testng.annotations.AfterMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.selenide.listener.SelenideCommandContext.Intent;

import static org.assertj.core.api.Assertions.assertThat;

public class SelenideCommandContextTest {

    @AfterMethod
    public void reset() {
        SelenideCommandContext.reset();
    }

    @DataProvider
    public Object[][] subjects() {
        return new Object[][]{
                {"click()",                         Intent.INTERACT},
                {"double click()",                  Intent.INTERACT},
                {"set value(hello)",                Intent.INTERACT},
                {"select option(Express)",          Intent.INTERACT},
                {"press enter()",                   Intent.INTERACT},
                {"val(abc)",                        Intent.INTERACT},
                {"val()",                           Intent.VERIFY},
                {"should have(text 'Total')",       Intent.VERIFY},
                {"should be(visible)",              Intent.VERIFY},
                {"should not be(visible)",          Intent.VERIFY},
                {"get text()",                      Intent.VERIFY},
                {"is displayed()",                  Intent.VERIFY},
                {"scroll to()",                     Intent.NEUTRAL},
                {"highlight()",                     Intent.NEUTRAL},
                {"http://localhost/orders",         Intent.UNKNOWN},
                {"Login as admin",                  Intent.UNKNOWN},
        };
    }

    @Test(dataProvider = "subjects")
    public void classifiesSelenideSubjects(String subject, Intent expected) {
        String method = SelenideCommandContext.methodOf(subject);
        assertThat(SelenideCommandContext.classify(method, subject)).isEqualTo(expected);
    }

    @Test
    public void innermostKnownCommandWinsAndUserStepsAreTransparent() {
        Object step = new Object(), click = new Object();
        SelenideCommandContext.begin(step, "Open order and submit");   // user step: UNKNOWN
        assertThat(SelenideCommandContext.current()).isEmpty();

        SelenideCommandContext.begin(click, "click()");
        assertThat(SelenideCommandContext.current()).get()
                .extracting(SelenideCommandContext.Command::intent).isEqualTo(Intent.INTERACT);

        SelenideCommandContext.end(click);
        assertThat(SelenideCommandContext.current()).isEmpty();
        SelenideCommandContext.end(step);
    }

    @Test
    public void elementCountedOncePerCommand() {
        Object cmd = new Object();
        SelenideCommandContext.begin(cmd, "should have(text 'x')");
        SelenideCommandContext.Command c = SelenideCommandContext.current().orElseThrow();
        assertThat(c.firstTouch("el-1")).isTrue();
        assertThat(c.firstTouch("el-1")).isFalse();
        assertThat(c.firstTouch("el-2")).isTrue();
        SelenideCommandContext.end(cmd);
    }

    @Test
    public void missedAfterEventIsTolerated() {
        Object outer = new Object(), inner = new Object();
        SelenideCommandContext.begin(outer, "click()");
        SelenideCommandContext.begin(inner, "get text()");   // its afterEvent never comes
        SelenideCommandContext.end(outer);
        assertThat(SelenideCommandContext.current()).isEmpty();
    }
}
