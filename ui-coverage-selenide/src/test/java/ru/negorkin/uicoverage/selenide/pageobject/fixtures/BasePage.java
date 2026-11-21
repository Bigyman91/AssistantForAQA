package ru.negorkin.uicoverage.selenide.pageobject.fixtures;

import com.codeborne.selenide.SelenideElement;

import static com.codeborne.selenide.Selenide.$;

/**
 * Base PageObject used to verify that {@link ru.negorkin.uicoverage.selenide.pageobject.JavaParserPageObjectScanner}
 * collects fields declared in a superclass.
 *
 * Not annotated with {@code @Page}: its elements are attributed to the page key
 * of each subclass that extends it.
 */
public class BasePage {

    protected SelenideElement header = $("header");

    protected SelenideElement footer = $("footer");
}
