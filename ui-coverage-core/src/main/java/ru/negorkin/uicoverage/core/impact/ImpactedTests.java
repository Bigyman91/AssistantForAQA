package ru.negorkin.uicoverage.core.impact;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Which tests touch the PageObjects changed in a commit / merge request.
 *
 * <pre>
 * java -cp ... ru.negorkin.uicoverage.core.impact.ImpactedTests target/ui-coverage $(git diff --name-only main)
 * java -cp ... ru.negorkin.uicoverage.core.impact.ImpactedTests --format surefire target/ui-coverage OrderPage.java
 *   → CatalogTest#search+filter,OrderTest#submit      (for mvn test -Dtest=...)
 * </pre>
 * Reads {@code <output-dir>/element-test-map.json} written by a previous full run.
 * Output: one test id per line ({@code list}, default), or a surefire {@code -Dtest} value.
 * Exit codes: 0 — ok (possibly empty), 2 — bad arguments / no map.
 */
public final class ImpactedTests {

    private ImpactedTests() {}

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        String format = "list";
        List<String> rest = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--format") && i + 1 < args.length) format = args[++i];
            else rest.add(args[i]);
        }
        if (rest.isEmpty() || !Set.of("list", "surefire").contains(format)) {
            err.println("usage: ImpactedTests [--format list|surefire] <output-dir> <changed-file>...");
            return 2;
        }
        Path map = Path.of(rest.get(0)).resolve(ElementTestMap.FILE);
        if (!Files.exists(map)) {
            err.println("No " + map + " — run the full suite with coverage first.");
            return 2;
        }
        SortedSet<String> tests = ElementTestMap.read(map).impacted(rest.subList(1, rest.size()));
        if (format.equals("surefire")) {
            if (!tests.isEmpty()) out.println(surefire(tests));
        } else {
            tests.forEach(out::println);
        }
        return 0;
    }

    /** {@code com.x.A#m1}, {@code com.x.A#m2}, {@code com.y.B#m3} → {@code A#m1+m2,B#m3}. */
    static String surefire(Collection<String> testIds) {
        Map<String, List<String>> byClass = new TreeMap<>();
        for (String id : testIds) {
            int hash = id.indexOf('#');
            String cls = hash < 0 ? id : id.substring(0, hash);
            String simple = cls.substring(cls.lastIndexOf('.') + 1);
            List<String> methods = byClass.computeIfAbsent(simple, k -> new ArrayList<>());
            if (hash >= 0) methods.add(id.substring(hash + 1));
        }
        StringJoiner sj = new StringJoiner(",");
        byClass.forEach((cls, methods) -> sj.add(methods.isEmpty() ? cls : cls + "#" + String.join("+", methods)));
        return sj.toString();
    }
}
