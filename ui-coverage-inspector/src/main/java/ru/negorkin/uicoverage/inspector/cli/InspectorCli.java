package ru.negorkin.uicoverage.inspector.cli;

import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.WebDriverRunner;
import ru.negorkin.uicoverage.inspector.PageInspection;
import ru.negorkin.uicoverage.inspector.UiInspector;
import ru.negorkin.uicoverage.inspector.codegen.Names;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.codeborne.selenide.Selenide.$;

/**
 * Inspect a page from the command line and generate PageObject drafts.
 *
 * <pre>
 * java -jar ui-coverage-inspector-&lt;version&gt;-cli.jar --url https://app/orders \
 *      --do "type:#login=admin" --do "type:#password=secret" --do "click:button[type=submit]" \
 *      --do "click:#open-filters" --out ./inspector --package my.pages
 * </pre>
 *
 * Steps ({@code --do}, in order, after the first capture): {@code click:<css>}, {@code type:<css>=<text>},
 * {@code open:<url>}, {@code wait:<ms>}, {@code capture}. Elements appearing after each step (modals,
 * menus) are collected; a step that changes the URL captures the new page.
 * Exit codes: 0 — ok, 1 — failure while inspecting, 2 — bad arguments.
 */
public final class InspectorCli {

    static final String USAGE = """
            usage: InspectorCli --url <url> [options]
              --url <url>          page to open first (required)
              --do <step>          click:<css> | type:<css>=<text> | open:<url> | wait:<ms> | capture  (repeatable)
              --out <dir>          output directory (default target/ui-inspector/cli)
              --package <pkg>      package of generated PageObjects (default generated.pages)
              --locator-style <s>  auto | css | xpath — locators in generated PageObjects (default auto)
              --name <Class>       class name for the first page's PageObject
              --browser <name>     Selenide browser (default chrome)
              --headed             show the browser (default headless)
              --wait <ms>          pause after the first page load (default 0)
            """;

    private InspectorCli() {}

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    /** Testable entry point: returns the exit code. */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        if (List.of(args).contains("--help") || List.of(args).contains("-h")) {
            out.print(USAGE);
            return 0;
        }
        Options o;
        try {
            o = Options.parse(args);
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.print(USAGE);
            return 2;
        }

        Configuration.browser = o.browser;
        Configuration.headless = !o.headed;
        UiInspector inspector = UiInspector.standalone();
        try {
            Selenide.open(o.url);
            pause(o.waitMs);
            inspector.capture(WebDriverRunner.getWebDriver(), o.name);
            for (String step : o.steps) {
                out.println("[inspector] " + step);
                execute(step, inspector);
            }
            inspector.write(o.out, o.basePackage, o.locatorStyle);
            for (PageInspection page : inspector.pages()) {
                out.printf("[inspector] %s: %d elements, %d modals%n",
                        page.pageKey().getTemplate(), page.elements().size(), page.modals().size());
            }
            out.println("[inspector] written to " + o.out.toAbsolutePath());
            return 0;
        } catch (Exception | AssertionError e) {   // Selenide's ElementNotFound is an AssertionError
            err.println("[inspector] failed: " + e.getMessage());
            return 1;
        } finally {
            Selenide.closeWebDriver();
        }
    }

    private static void execute(String step, UiInspector inspector) {
        int colon = step.indexOf(':');
        String verb = colon < 0 ? step : step.substring(0, colon);
        String arg = colon < 0 ? "" : step.substring(colon + 1);
        switch (verb) {
            case "click" -> $(arg).click();
            case "type" -> {
                int eq = arg.indexOf('=');
                if (eq < 0) throw new IllegalArgumentException("type:<css>=<text> expected, got " + step);
                $(arg.substring(0, eq)).setValue(arg.substring(eq + 1));
            }
            case "open" -> Selenide.open(arg);
            case "wait" -> pause(Long.parseLong(arg));
            case "capture" -> inspector.capture(WebDriverRunner.getWebDriver());
            default -> throw new IllegalArgumentException("Unknown step: " + step);
        }
        inspector.drain(WebDriverRunner.getWebDriver());   // what the step revealed; full capture on URL change
    }

    private static void pause(long ms) {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ── arguments ─────────────────────────────────────────────────────────────

    record Options(String url, List<String> steps, Path out, String basePackage, LocatorStyle locatorStyle,
                   String name, String browser, boolean headed, long waitMs) {

        static Options parse(String[] args) {
            String url = null, basePackage = "generated.pages", name = null, browser = "chrome";
            Path out = Path.of("target", "ui-inspector", "cli");
            boolean headed = false;
            long waitMs = 0;
            LocatorStyle locatorStyle = LocatorStyle.AUTO;
            List<String> steps = new ArrayList<>();
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                switch (a) {
                    case "--url" -> url = value(args, ++i, a);
                    case "--do" -> steps.add(value(args, ++i, a));
                    case "--out" -> out = Path.of(value(args, ++i, a));
                    case "--package" -> basePackage = value(args, ++i, a);
                    case "--locator-style" -> locatorStyle = LocatorStyle.parse(value(args, ++i, a));
                    case "--name" -> name = Names.withSuffix(Names.pascal(value(args, ++i, a)), "Page");
                    case "--browser" -> browser = value(args, ++i, a);
                    case "--headed" -> headed = true;
                    case "--wait" -> waitMs = parseLong(value(args, ++i, a), a);
                    default -> throw new IllegalArgumentException("Unknown option: " + a);
                }
            }
            if (url == null) throw new IllegalArgumentException("--url is required");
            return new Options(url, steps, out, basePackage, locatorStyle, name, browser, headed, waitMs);
        }

        private static String value(String[] args, int i, String option) {
            if (i >= args.length) throw new IllegalArgumentException(option + " needs a value");
            return args[i];
        }

        private static long parseLong(String v, String option) {
            try {
                return Long.parseLong(v);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(option + " expects milliseconds, got " + v);
            }
        }
    }
}
