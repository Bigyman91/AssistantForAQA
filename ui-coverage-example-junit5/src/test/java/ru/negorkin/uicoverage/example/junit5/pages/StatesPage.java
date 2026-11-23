package ru.negorkin.uicoverage.example.junit5.pages;

import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$;

/** Expected states per field: the report shows which of them no test has seen. */
@Page(url = "/states.html")
public class StatesPage {

    @UiElement(name = "Email", states = {"empty", "filled", "invalid"})
    public SelenideElement email = $("[name=email]");

    @UiElement(name = "Agree", states = {"checked", "unchecked"})
    public SelenideElement agree = $("#agree");

    @UiElement(name = "Submit", states = {"disabled", "enabled"})
    public SelenideElement submit = $("#submit");

    @UiElement(name = "More", states = {"collapsed", "expanded"})
    public SelenideElement more = $("#more");
}
