package ru.negorkin.uicoverage.selenide.pageobject.fixtures;

import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;

import static com.codeborne.selenide.Selenide.$;

/**
 * Fixture for {@code @Page(aliases = …)}: the drawer lives on {@code /reviews/{id}} but is declared
 * for the list page {@code /reviews} — like react-admin's edit form in a persistent drawer.
 */
@Page(url = "/reviews", aliases = {"/reviews/{id}", "/reviews/new"})
public class ReviewsPage {

    private SelenideElement row = $(".review-row");

    private SelenideElement drawerComment = $("textarea[name=comment]");
}
