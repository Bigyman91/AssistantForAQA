package ru.negorkin.uicoverage.core.diff;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Compare two coverage reports.
 *
 * <pre>
 * java -cp ... ru.negorkin.uicoverage.core.diff.DiffReports base/report.json target/ui-coverage/report.json \
 *      --format md --out coverage-diff.md --fail-on-regression
 * </pre>
 * Formats: {@code md} (merge/pull request comment, default), {@code text}, {@code codequality} (GitLab).
 * Exit codes: 0 — ok, 1 — regression with {@code --fail-on-regression}, 2 — bad arguments / unreadable report.
 */
public final class DiffReports {

    private DiffReports() {}

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        String format = "md";
        Path outFile = null;
        boolean failOnRegression = false;
        Path base = null, current = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--format" -> format = i + 1 < args.length ? args[++i] : "";
                case "--out" -> outFile = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--fail-on-regression" -> failOnRegression = true;
                default -> {
                    if (base == null) base = Path.of(args[i]);
                    else if (current == null) current = Path.of(args[i]);
                    else return usage(err, "unexpected argument " + args[i]);
                }
            }
        }
        if (base == null || current == null) return usage(err, "base and current reports are required");
        if (!format.equals("md") && !format.equals("text") && !format.equals("codequality")) {
            return usage(err, "unknown format " + format);
        }

        ReportDiff diff;
        try {
            diff = ReportDiff.compare(base, current);
        } catch (UncheckedIOException e) {
            err.println("[UiCoverage] " + e.getMessage());
            return 2;
        }
        String text = switch (format) {
            case "text" -> diff.toText() + "\n";
            case "codequality" -> diff.toCodeQuality() + "\n";
            default -> diff.toMarkdown();
        };
        if (outFile != null) {
            try {
                if (outFile.getParent() != null) Files.createDirectories(outFile.getParent());
                Files.writeString(outFile, text, StandardCharsets.UTF_8);
            } catch (IOException e) {
                err.println("[UiCoverage] cannot write " + outFile + ": " + e.getMessage());
                return 2;
            }
            out.println(diff.toText());
        } else {
            out.print(text);
        }
        return failOnRegression && diff.isRegression() ? 1 : 0;
    }

    private static int usage(PrintStream err, String problem) {
        err.println(problem);
        err.println("usage: DiffReports <base report.json> <current report.json> [--format md|text|codequality]"
                + " [--out file] [--fail-on-regression]");
        return 2;
    }
}
