package ru.negorkin.uicoverage.selenide.pageobject.jarfixtures;

import com.codeborne.selenide.SelenideElement;
import org.openqa.selenium.support.FindBy;
import org.openqa.selenium.support.How;

/** Compiled-only base class (its source is not in the scanned root) — two levels above the PageObject. */
public class JarRootPage {

    @FindBy(how = How.ID, using = "logout")
    public SelenideElement logout;
}
