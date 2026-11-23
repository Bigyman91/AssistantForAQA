package ru.negorkin.uicoverage.example.junit5.pages;

import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$;

/** Content of {@code <iframe id="note" srcdoc="...">}: no own URL → page "parent::frame selector". */
@Page(url = "/frames.html::#note")
public class NoteFrame {

    @UiElement(name = "Got it")
    public SelenideElement ok = $(".ok");
}
