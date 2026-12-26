package ant.core;

import ant.config.AntConfig;
import ant.config.AntEnvironment;
import ant.event.AntEvent;
import ant.event.AntEvent.Kind;
import ant.event.AntEvent.Status;
import ant.event.AntEventBus;
import ant.logger.AntLogger;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

/** One scope per invocation. A nested JUnit run restores its caller's scope. */
public final class AntCore implements AutoCloseable {
    private static final ThreadLocal<AntCore> CURRENT = new ThreadLocal<>();
    private final AntCore parent = CURRENT.get();
    private final AntEventBus bus = new AntEventBus();
    private final java.util.Map<String, Object> data = new java.util.HashMap<>();
    private final java.util.List<AssertionError> softFailures = new java.util.ArrayList<>();
    private final java.util.List<String> steps = new java.util.ArrayList<>();
    private final long start = System.nanoTime();
    private final AntConfig config;
    private final AntEnvironment environment;
    private final java.util.Map<Class<?>, Object> services = new java.util.HashMap<>();
    private final AntLogger logger;
    private final String name;
    private Status outcome = Status.PASS;
    private Throwable failure;

    private AntCore(String name, AntConfig config) {
        this.name = name;
        this.config = config;
        this.environment = new AntEnvironment(config);
        logger = new AntLogger(name, config.getString("ant.log.level", "INFO"));
        bus.subscribe(logger::log);
    }

    public static AntCore start(String name, AntConfig config) {
        AntCore scope = new AntCore(name, config);
        CURRENT.set(scope);
        scope.emit(Kind.TEST, "run", config.environment(), Status.START, scope.start, null);
        return scope;
    }

    private static AntCore current() {
        AntCore scope = CURRENT.get();
        if (scope == null) throw new IllegalStateException("No active Ant test on this thread");
        return scope;
    }

    public static AntConfig config() { return current().config; }
    public static AntEnvironment environment() { return current().environment; }
    public static <T> T service(Class<T> type, Supplier<T> create) {
        return type.cast(current().services.computeIfAbsent(type, ignored -> create.get()));
    }
    public static java.util.Map<String, Object> data() { return current().data; }
    public static AntLogger logger() { return current().logger; }
    public static AntEventBus events() { return current().bus; }
    public static java.util.List<AssertionError> softFailures() { return current().softFailures; }

    public static void locatorEvent(String action, String name, String diagnostic, boolean success) {
        AntCore scope = CURRENT.get();
        if (scope != null) scope.emit(Kind.LOCATOR, action, name + " " + diagnostic,
                success ? Status.PASS : Status.TIMEOUT, System.nanoTime(), null);
    }

    public static void run(Kind kind, String action, String target, Runnable work) {
        measure(kind, action, target, () -> { work.run(); return null; });
    }

    public static <T> T measure(Kind kind, String action, String target, Supplier<T> work) {
        AntCore scope = CURRENT.get();
        if (scope == null) return work.get();
        long started = System.nanoTime();
        T result;
        try {
            result = work.get();
        } catch (RuntimeException | Error error) {
            scope.emit(kind, action, target, Status.FAIL, started, error);
            throw error;
        }
        Status status = kind == Kind.WAIT && Boolean.FALSE.equals(result) ? Status.TIMEOUT : Status.PASS;
        scope.emit(kind, action, target, status, started, null);
        return result;
    }

    @FunctionalInterface
    public interface StepBody<T> {
        T execute() throws Throwable;
    }

    public static <T> T step(String label, StepBody<T> body) throws Throwable {
        AntCore scope = CURRENT.get();
        if (scope == null) return body.execute();
        if (label.isBlank()) throw new IllegalArgumentException("AntStep needs a nonblank label");
        long started = System.nanoTime();
        scope.steps.add(label);
        try {
            int pending = scope.softFailures.size();
            scope.emit(Kind.STEP, label, "", Status.START, started, null);
            T result = body.execute();
            boolean failed = scope.softFailures.size() > pending;
            scope.emit(Kind.STEP, label, "", failed ? Status.FAIL : Status.PASS, started,
                    failed ? scope.softFailures.getLast() : null);
            return result;
        } catch (Throwable error) {
            scope.emit(Kind.STEP, label, "", Status.FAIL, started, error);
            throw error;
        } finally {
            scope.steps.removeLast();
        }
    }

    private void emit(Kind kind, String action, String target, Status status, long since, Throwable error) {
        bus.publish(new AntEvent(Instant.now(), name, kind, action, target, status,
                Duration.ofNanos(System.nanoTime() - since), error == null ? "" : error.getClass().getSimpleName(), steps));
    }

    public void failed(Throwable error, boolean skipped) {
        outcome = skipped ? Status.SKIP : Status.FAIL;
        failure = error;
    }

    @Override
    public void close() {
        if (this != current()) throw new IllegalStateException("Ant scopes must close in reverse order");
        try {
            emit(Kind.TEST, "run", config.environment(), outcome, start, failure);
        } finally {
            bus.clear();
            softFailures.clear();
            data.clear();
            services.clear();
            if (parent == null) CURRENT.remove();
            else CURRENT.set(parent);
        }
    }
}
