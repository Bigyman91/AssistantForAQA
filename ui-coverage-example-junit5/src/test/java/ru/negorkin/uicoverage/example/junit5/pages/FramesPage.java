package ru.negorkin.uicoverage.example.junit5.pages;

import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$;

@Page(url = "/frames.html")
public class FramesPage {

    @UiElement(name = "Top button")
    public SelenideElement topButton = $("[data-testid=top-button]");
}
