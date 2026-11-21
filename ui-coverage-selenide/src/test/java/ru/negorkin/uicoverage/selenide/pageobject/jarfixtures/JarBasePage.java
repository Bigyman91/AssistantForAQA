package ru.negorkin.uicoverage.selenide.pageobject.jarfixtures;

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import org.openqa.selenium.support.FindBy;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$;

/** Compiled-only base class, as if it came from a jar of shared PageObjects. */
public class JarBasePage extends JarRootPage {

    @UiElement(name = "Header")
    @FindBy(css = "header")
    public SelenideElement header;

    @FindBy(xpath = "//nav//a")
    public ElementsCollection menuLinks;

    /** $(...) initializer: invisible to reflection → dynamic. */
    public SelenideElement search = $("#q");

    @UiElement(ignore = true)
    @FindBy(css = ".debug")
    public SelenideElement debug;
}
