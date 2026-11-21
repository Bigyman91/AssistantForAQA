package ru.negorkin.uicoverage.selenide.listener;

import org.openqa.selenium.WebElement;
import ru.negorkin.uicoverage.core.model.InteractionType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Per-thread stack of running Selenide commands, fed by {@link SelenideCoverageListener}.
 *
 * <p>Selenide implements one test-level command with several WebDriver calls — e.g. {@code click()}
 * first calls {@code isDisplayed()}, {@code shouldHave(text(..))} polls {@code getText()}.
 * The WebDriver listener asks this context for the <i>intent</i> of the current command so that
 * a click is recorded as INTERACTED (not VERIFIED), and each element is counted once per command.</p>
 */
public final class SelenideCommandContext {

    /** What a Selenide command means for coverage. */
    public enum Intent {
        INTERACT,
        VERIFY,
        /** Known command that does not count as coverage: scrollTo, highlight, screenshot... */
        NEUTRAL,
        /** Not an element command we recognise (e.g. a user step) — transparent. */
        UNKNOWN;

        InteractionType toInteraction() {
            return switch (this) {
                case INTERACT -> InteractionType.INTERACTED;
                case VERIFY   -> InteractionType.VERIFIED;
                default       -> null;
            };
        }
    }

    /** A running command. */
    public static final class Command {
        private final Object token;
        private final String method;
        private final Intent intent;
        private final Set<String> touchedIds = new HashSet<>();
        private List<WebElement> lastFound = List.of();
        private boolean touched;

        Command(Object token, String method, Intent intent) {
            this.token  = token;
            this.method = method;
            this.intent = intent;
        }

        public String method() { return method; }
        public Intent intent() { return intent; }

        public InteractionType interaction() { return intent.toInteraction(); }

        /**
         * Record an element-level touch. Returns true the first time an element id is reported
         * within this command (so polling {@code should*} counts once).
         */
        public boolean firstTouch(String elementId) {
            touched = true;
            return elementId == null || touchedIds.add(elementId);
        }

        /** Whether any element-level WebDriver event happened during the command. */
        public boolean wasTouched() { return touched; }

        /** Selenide looks the subject up right before acting: the last lookup result is the subject. */
        public void recordFound(List<WebElement> found) {
            if (found != null && !found.isEmpty()) lastFound = List.copyOf(found);
        }

        /** Element(s) found last during the command — its subject. */
        public List<WebElement> lastFound() { return lastFound; }
    }

    private static final ThreadLocal<Deque<Command>> STACK = ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * Called when a recognised command ends. Commands Selenide implements in JavaScript
     * ({@code selectOption}, {@code getText} of a select...) produce no element-level WebDriver events;
     * the handler credits their subject instead.
     */
    private static volatile Consumer<Command> completionHandler = c -> { };

    private SelenideCommandContext() {}

    public static void onCommandEnd(Consumer<Command> handler) {
        completionHandler = handler != null ? handler : c -> { };
    }

    static void begin(Object token, String subject) {
        String method = methodOf(subject);
        STACK.get().push(new Command(token, method, classify(method, subject)));
    }

    static void end(Object token) {
        Deque<Command> stack = STACK.get();
        // pop up to and including the matching command (tolerates a missed afterEvent)
        Iterator<Command> it = stack.iterator();
        while (it.hasNext()) {
            Command c = it.next();
            if (c.token == token) {
                while (stack.peek() != c) stack.pop();
                stack.pop();
                if (c.intent != Intent.UNKNOWN) completionHandler.accept(c);
                return;
            }
        }
    }

    /** Innermost running command with a recognised intent; empty outside Selenide commands. */
    public static Optional<Command> current() {
        for (Command c : STACK.get()) {
            if (c.intent != Intent.UNKNOWN) return Optional.of(c);
        }
        return Optional.empty();
    }

    public static void reset() {
        STACK.get().clear();
    }

    // ── classification ───────────────────────────────────────────────────────

    private static final Set<String> INTERACT = Set.of(
            "click", "double click", "context click", "set value", "append", "type", "clear",
            "press", "press enter", "press tab", "press escape", "send keys", "submit",
            "select option", "select option by value", "select option containing text",
            "select radio", "set selected", "hover", "drag and drop", "drag and drop to",
            "upload file", "upload from classpath", "paste", "tap");

    private static final Set<String> VERIFY = Set.of(
            "get text", "text", "get value", "inner text", "inner html", "get own text", "get own texts",
            "get attribute", "attr", "get dom attribute", "get dom property", "get css value", "data",
            "is displayed", "is enabled", "is selected", "exists", "has", "is", "is image",
            "get selected text", "get selected value", "get selected option", "get selected options",
            "texts", "size", "get tag name", "get size", "get location", "get rect");

    private static final Set<String> NEUTRAL = Set.of(
            "scroll to", "scroll into view", "scroll into center", "highlight", "screenshot",
            "screenshot as image", "download", "to web element", "get wrapped element", "execute",
            "as", "find", "find all", "first", "last", "get", "filter", "filter by", "exclude",
            "exclude with", "snapshot", "as dynamic iterable", "as fixed iterable");

    /** {@code "should have(text 'x')"} → {@code "should have"}. */
    static String methodOf(String subject) {
        if (subject == null) return "";
        int p = subject.indexOf('(');
        return (p >= 0 ? subject.substring(0, p) : subject).trim().toLowerCase(java.util.Locale.ROOT);
    }

    static Intent classify(String method, String subject) {
        if (method.startsWith("should") || method.startsWith("wait until") || method.startsWith("wait while")) {
            return Intent.VERIFY;
        }
        if (method.equals("val")) {
            // val() reads, val("x") writes
            return subject != null && subject.matches("val\\(\\s*\\)") ? Intent.VERIFY : Intent.INTERACT;
        }
        if (INTERACT.contains(method)) return Intent.INTERACT;
        if (VERIFY.contains(method))   return Intent.VERIFY;
        if (NEUTRAL.contains(method))  return Intent.NEUTRAL;
        return Intent.UNKNOWN;
    }
}
