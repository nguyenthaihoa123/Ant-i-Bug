package ant.junit;

import ant.config.AntWebConfig;
import ant.config.AntConfig;
import ant.api.AntApiFixtures;
import ant.core.AntCore;
import ant.assertions.AntSoftAssert;
import ant.report.AntReport;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import ant.web.AntWeb;
import ant.web.AntWebFixture;
import ant.web.AntWebSession;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.opentest4j.TestAbortedException;

import java.lang.reflect.Method;
import java.util.List;

public final class AntWebExtension implements BeforeEachCallback, AfterEachCallback, ParameterResolver,
        TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler, AfterTestExecutionCallback {
    private static final ExtensionContext.Namespace STORE = ExtensionContext.Namespace.create(AntWebExtension.class);
    private static final ExtensionContext.Namespace FIXTURES =
            ExtensionContext.Namespace.create(AntWebExtension.class, FixtureCatalog.class);

    @Override
    public void beforeEach(ExtensionContext context) throws InterruptedException {
        Class<?> testClass = context.getRequiredTestClass();
        AntConfig settings = AntConfig.load(testClass);
        var attempt = AntInvocations.current(context);
        if (attempt == null && context.getRequiredTestMethod().isAnnotationPresent(AntRetry.class)) {
            throw new ExtensionConfigurationException("Use @AntTest instead of @Test with @AntRetry");
        }
        if (attempt != null && attempt.number > 1) Thread.sleep(attempt.delay);
        boolean apiOnly = ant.test.AntApiTest.class.isAssignableFrom(testClass);
        AntBrowser engine = apiOnly ? null : attempt == null ? AntBrowser.configured(settings) : attempt.browser;
        String platform = apiOnly ? "API" : engine.name();
        AntCore scope = AntCore.start(testName(context) + "-" + platform, settings);
        context.getStore(STORE).put(AntCore.class, scope);
        if (settings.getBoolean("ant.report.enabled", true)) {
            var runReport = context.getConfigurationParameter(AntRunner.REPORT);
            var report = context.getRoot().getStore(STORE).getOrComputeIfAbsent(AntReport.class,
                    key -> new AntReport(runReport.orElse(settings.getString("ant.report.directory", "target/ant-report")),
                            runReport.isPresent()), AntReport.class);
            String id = attempt == null ? context.getUniqueId()
                    : context.getParent().orElseThrow().getUniqueId() + "/" + attempt.row.index();
            var run = report.begin(id + "/" + platform, testClass.getName(), testName(context), settings.environment(), platform,
                    attempt == null ? "" : attempt.row.name(), attempt == null ? 1 : attempt.number);
            AntCore.events().subscribe(run::accept);
            context.getStore(STORE).put(AntReport.Run.class, run);
        }
        FixtureCatalog catalog = context.getRoot().getStore(FIXTURES)
                .getOrComputeIfAbsent(testClass.getClassLoader(), FixtureCatalog::discover, FixtureCatalog.class);
        catalog.registerApi(AntApiFixtures.current());
        if (apiOnly) return;
        boolean video = settings.getBoolean("ant.video", false);
        boolean captureSteps = settings.getBoolean("ant.captureOnStep", false);
        boolean traceOnFailure = settings.getBoolean("ant.traceOnFailure", true);
        AntWebConfig config = AntWebConfig.from(settings, defaultBaseUrl(testClass));
        var profile = SessionCache.profile(context, settings);
        WebRuntime runtime = classContext(context).getStore(STORE)
                .getOrComputeIfAbsent(new RuntimeKey(testClass, engine), key -> WebRuntime.start(engine, config.headless(), catalog.instantiate()),
                        WebRuntime.class);
        Browser browser = runtime.browserOnTestThread();
        String state = SessionCache.resolve(context, settings, config, browser, runtime.fixtures(), profile);
        AntWebSession session = new AntWebSession(browser, config, state, video, traceOnFailure);
        context.getStore(STORE).put(AntWebSession.class, session);
        if (captureSteps) subscribeCapture(context, session);
        try {
            installFixtures(runtime.fixtures(), session.web());
            context.getRequiredTestInstances().getAllInstances().forEach(session::injectPages);
        } catch (RuntimeException | Error failure) {
            captureFailure(context, session, failure);
            throw failure;
        }
    }

    static ant.event.AntEventBus.Registration subscribeCapture(ExtensionContext context, AntWebSession session) {
        var reportRun = context.getStore(STORE).get(AntReport.Run.class, AntReport.Run.class);
        return AntCore.events().subscribe(event -> {
            if (event.kind() != ant.event.AntEvent.Kind.STEP ||
                    event.status() == ant.event.AntEvent.Status.START) return;
            try {
                session.captureStep(testName(context)).ifPresent(path -> {
                    if (reportRun != null) reportRun.stepImage(event, path);
                    context.publishReportEntry("Ant step screenshot", path.toString());
                });
            } catch (java.io.IOException | RuntimeException failure) {
                ant.logger.AntLogger.warn("Step screenshot failed " + failure.getClass().getSimpleName());
            }
        });
    }

    static void installFixtures(List<AntWebFixture> fixtures, AntWeb web) {
        for (AntWebFixture fixture : fixtures) {
            try {
                fixture.install(web.context());
            } catch (Exception failure) {
                throw new ExtensionConfigurationException(
                        "Failed to install Ant Web fixture " + fixture.getClass().getName(), failure);
            }
        }
    }

    @Override
    public void handleTestExecutionException(ExtensionContext context, Throwable failure) throws Throwable {
        captureFailure(context, context.getStore(STORE).get(AntWebSession.class, AntWebSession.class), failure);
        var attempt = AntInvocations.current(context);
        if (attempt != null && attempt.canRetry(failure) && AntCore.softFailures().isEmpty()) {
            attempt.retry = true;
            throw new TestAbortedException("Temporary failure, retrying", failure);
        }
        throw failure;
    }

    @Override
    public void afterTestExecution(ExtensionContext context) {
        if (!AntCore.softFailures().isEmpty()) {
            captureFailure(context, context.getStore(STORE).get(AntWebSession.class, AntWebSession.class),
                    AntCore.softFailures().getFirst());
        }
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable failure) throws Throwable {
        captureFailure(context, context.getStore(STORE).get(AntWebSession.class, AntWebSession.class), failure);
        throw failure;
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable failure) throws Throwable {
        captureFailure(context, context.getStore(STORE).get(AntWebSession.class, AntWebSession.class), failure);
        throw failure;
    }

    @Override
    public void afterEach(ExtensionContext context) throws Exception {
        AntCore scope = context.getStore(STORE).remove(AntCore.class, AntCore.class);
        if (scope == null) return;
        try (scope) {
            Throwable failure = context.getExecutionException().orElse(null);
            AssertionError soft = null;
            try {
                AntSoftAssert.assertAll();
            } catch (AssertionError error) {
                if (failure == null || failure instanceof TestAbortedException) {
                    soft = error;
                    failure = error;
                } else failure.addSuppressed(error);
            }
            var attempt = AntInvocations.current(context);
            if (failure != null) {
                if (attempt != null && attempt.retry && failure instanceof TestAbortedException) {
                    scope.failed(failure.getCause(), false);
                }
                else scope.failed(failure, failure instanceof TestAbortedException);
            }
            try (var fixtures = AntApiFixtures.current()) {
                closeSession(context, failure);
                if (soft != null) throw soft;
            } catch (Exception | Error error) {
                if (failure != null && !(failure instanceof TestAbortedException) && failure != error) {
                    failure.addSuppressed(error);
                    return;
                }
                if (attempt != null) attempt.retry = false;
                scope.failed(error, false);
                throw error;
            }
        }
    }

    private void closeSession(ExtensionContext context, Throwable failure) throws Exception {
        AntWebSession session = context.getStore(STORE).remove(AntWebSession.class, AntWebSession.class);
        if (session == null) {
            return;
        }
        try {
            try (session) {
                if (failure == null) {
                    session.captureSuccess(testName(context)).ifPresent(path -> attach(context, path));
                } else {
                    captureFailure(context, session, failure);
                }
            }
            session.finalizedArtifacts().ifPresent(path -> {
                context.publishReportEntry("Ant media", path.toString());
                var run = context.getStore(STORE).get(AntReport.Run.class, AntReport.Run.class);
                if (run != null) run.media(path);
            });
        } catch (Exception | Error cleanupFailure) {
            if (failure == null || failure instanceof TestAbortedException) {
                throw cleanupFailure;
            }
            failure.addSuppressed(cleanupFailure);
        }
    }

    private static void captureFailure(ExtensionContext context, AntWebSession session, Throwable failure) {
        if (session == null || failure == null || failure instanceof TestAbortedException) {
            return;
        }
        try {
            session.captureFailure(testName(context))
                    .ifPresent(path -> attach(context, path));
        } catch (Exception | Error artifactFailure) {
            failure.addSuppressed(artifactFailure);
        }
    }

    private static void attach(ExtensionContext context, java.nio.file.Path path) {
        context.publishReportEntry("Ant Web artifacts", path.toString());
        var run = context.getStore(STORE).get(AntReport.Run.class, AntReport.Run.class);
        if (run != null) run.artifacts(path);
    }

    private static String testName(ExtensionContext context) {
        var attempt = AntInvocations.current(context);
        return context.getRequiredTestClass().getSimpleName() + "-" + context.getRequiredTestMethod().getName()
                + (attempt == null ? "" : "-row" + attempt.row.index() + "-attempt" + attempt.number);
    }

    // Jupiter closes each AutoCloseable runtime when the class store is closed.
    private record RuntimeKey(Class<?> testClass, AntBrowser browser) {}

    @Override
    public boolean supportsParameter(ParameterContext parameter, ExtensionContext context) {
        return parameter.getParameter().getType() == AntWeb.class
                && parameter.getDeclaringExecutable() instanceof Method && context.getTestMethod().isPresent();
    }

    @Override
    public Object resolveParameter(ParameterContext parameter, ExtensionContext context) {
        AntWebSession session = context.getStore(STORE).get(AntWebSession.class, AntWebSession.class);
        if (session == null) {
            throw new ParameterResolutionException("AntWeb is available inside a case annotated with @AntData.");
        }
        return session.web();
    }

    private static ExtensionContext classContext(ExtensionContext context) {
        ExtensionContext current = context;
        while (current.getTestMethod().isPresent()) {
            current = current.getParent().orElseThrow();
        }
        return current;
    }

    private static String defaultBaseUrl(Class<?> testClass) {
        for (Class<?> current = testClass; current != null; current = current.getEnclosingClass()) {
            AntWebTest test = current.getAnnotation(AntWebTest.class);
            if (test != null) {
                return test.baseUrl();
            }
        }
        return "";
    }

    private record WebRuntime(Playwright playwright, Browser browser, Thread thread,
                              List<AntWebFixture> fixtures) implements AutoCloseable {
        static WebRuntime start(AntBrowser engine, boolean headless, List<AntWebFixture> fixtures) {
            Playwright playwright = Playwright.create();
            try {
                AntWebSession.registerSelectors(playwright);
                Browser browser = engine.engine(playwright).launch(new BrowserType.LaunchOptions().setHeadless(headless));
                return new WebRuntime(playwright, browser, Thread.currentThread(), fixtures);
            } catch (RuntimeException | Error failure) {
                try {
                    playwright.close();
                } catch (RuntimeException | Error cleanupError) {
                    failure.addSuppressed(cleanupError);
                }
                throw failure;
            }
        }

        Browser browserOnTestThread() {
            if (Thread.currentThread() != thread) {
                throw new IllegalStateException("Run the cases of an @AntWebTest class on the same JUnit thread.");
            }
            return browser;
        }

        @Override
        public void close() {
            Browser ownedBrowser = browserOnTestThread();
            try (playwright) {
                ownedBrowser.close();
            }
        }
    }
}
