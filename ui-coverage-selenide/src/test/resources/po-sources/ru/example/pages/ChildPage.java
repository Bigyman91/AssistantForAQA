package ru.example.pages;

import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.pageobject.jarfixtures.JarBasePage;

import static com.codeborne.selenide.Selenide.$;

@Page(url = "/child")
public class ChildPage extends JarBasePage {
    public SelenideElement own = $("#own");
}
