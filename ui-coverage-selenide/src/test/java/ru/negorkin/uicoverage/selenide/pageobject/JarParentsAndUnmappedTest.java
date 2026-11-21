package ru.negorkin.uicoverage.selenide.pageobject;

import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Scanned root {@code src/test/resources/po-sources} has PageObject sources whose base classes exist only
 * as compiled classes ({@code jarfixtures}) — like a shared PageObject jar.
 */
public class JarParentsAndUnmappedTest {

    private final CoverageInventory inventory = new CoverageInventory();
    private JavaParserPageObjectScanner scanner;
    private Map<String, CoverageEntry> child;

    @BeforeClass
    public void scan() {
        scanner = new JavaParserPageObjectScanner(List.of(Path.of("src/test/resources/po-sources")), List.of(),
                true, 5, Map.of(), new UrlNormalizer("", List.of(), List.of()), inventory, new PageObjectRegistry());
        scanner.scan();
        child = inventory.entriesForPage(new PageKey("/child")).stream()
                .collect(Collectors.toMap(CoverageEntry::getDeclaredIn, Function.identity()));
    }

    @Test
    public void fieldsOfCompiledParentsComeFromReflection() {
        assertThat(child).containsOnlyKeys(
                "ChildPage#own", "JarBasePage#header", "JarBasePage#menuLinks", "JarBasePage#search", "JarRootPage#logout");

        assertThat(child.get("JarBasePage#header").getLocator()).isEqualTo("header");
        assertThat(child.get("JarBasePage#header").getDisplayName()).isEqualTo("Header");
        assertThat(child.get("JarBasePage#menuLinks").getLocator()).isEqualTo("//nav//a");
        assertThat(child.get("JarBasePage#menuLinks").isCollection()).isTrue();
        assertThat(child.get("JarRootPage#logout").getLocator()).as("@FindBy(how, using)").isEqualTo("#logout");
    }

    @Test
    public void dollarInitializersOfCompiledParentsAreDynamic() {
        assertThat(child.get("JarBasePage#search").getSelectorResolution()).isEqualTo("dynamic");
        assertThat(child.get("JarBasePage#search").getLocator()).isNull();
    }

    @Test
    public void unmappedClassesExcludeBaseClassesOfMappedPages() {
        assertThat(scanner.unmappedClasses()).containsExactly("ru.example.pages.HelperWidget");
        assertThat(inventory.entriesForPage(new PageKey("/other")))
                .extracting(CoverageEntry::getDeclaredIn).containsExactly("LocalBase#footer");
    }
}
