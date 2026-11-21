package ru.negorkin.uicoverage.example.plain;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.example.plain.pages.DemoPage;
import ru.negorkin.uicoverage.fixtures.LocalSite;

/**
 * Second test class: with {@code forkCount=2} it runs in another JVM than {@link PlainCatalogTest},
 * and the merged report must contain both pages (checked by {@code MergedReportCheck}).
 */
public class PlainDemoTest {

    private LocalSite site;

    @BeforeClass
    public void setUp() {
        site = LocalSite.start();
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.baseUrl = site.baseUrl();
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
        site.close();
    }

    @Test
    public void fillsTheOrderForm() {
        Selenide.open("/demo.html");
        DemoPage page = new DemoPage();
        page.addressInput.setValue("Main street 1");
        page.phoneInput.setValue("+100");
        page.promoInput.setValue("SALE");
        page.applyPromoButton.click();
        page.totalPrice.getText();
        page.cancelButton.click();
    }
}
