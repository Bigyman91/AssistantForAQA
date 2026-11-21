package ru.negorkin.uicoverage.inspector.cli;

import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.fixtures.LocalSite;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

public class InspectorCliTest {

    private LocalSite site;

    @BeforeClass
    public void startSite() {
        site = LocalSite.start();
    }

    @AfterClass(alwaysRun = true)
    public void stopSite() {
        site.close();
    }

    private record Result(int code, String out, String err) {}

    private static Result run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(), err = new ByteArrayOutputStream();
        int code = InspectorCli.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    @Test
    public void inspectsPageWithStepsAndWritesPageObjects() throws IOException {
        Path out = Path.of("target", "cli-test");
        // a step on an element that does not exist yet (it lives in the closed portal) fails the run cleanly
        Result r = run("--url", site.baseUrl() + "/orders.html",
                "--do", "type:[placeholder]=ignored",
                "--out", out.toString(), "--name", "orders", "--package", "cli.pages");
        assertThat(r.code()).isEqualTo(1);
        assertThat(r.err()).contains("[inspector] failed");

        r = run("--url", site.baseUrl() + "/orders.html",
                "--do", "click:#open-filters",
                "--do", "type:[placeholder='Номер заказа']=42",
                "--do", "click:.apply",
                "--out", out.toString(), "--name", "orders", "--package", "cli.pages");
        assertThat(r.code()).as(r.err()).isZero();
        assertThat(r.out()).contains("/orders.html", "written to");

        Path pkg = out.resolve("pageobjects/cli/pages");
        assertThat(pkg.resolve("OrdersPage.java")).exists();
        assertThat(pkg.resolve("FiltryModal.java")).content().contains("primenitButton");
        assertThat(Files.readString(out.resolve("elements.md"))).contains("Модалка «Фильтры»");
    }

    @Test
    public void badArgumentsExitWith2() {
        Result r = run("--out", "x");
        assertThat(r.code()).isEqualTo(2);
        assertThat(r.err()).contains("--url is required", "usage:");

        assertThat(run("--url", "http://x", "--wait", "soon").err()).contains("--wait expects milliseconds");
        assertThat(run("--url", "http://x", "--bogus").code()).isEqualTo(2);
    }

    @Test
    public void helpExitsWith0() {
        Result r = run("--help");
        assertThat(r.code()).isZero();
        assertThat(r.out()).contains("usage:", "--do <step>");
    }
}
