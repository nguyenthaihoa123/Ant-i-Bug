package ant.web;

import ant.config.AntWebConfig;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Tracing;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;

/** Owns the resources used by one JUnit invocation. */
public final class AntWebSession implements AutoCloseable {
    private final Thread thread = Thread.currentThread();
    private final AntWebConfig config;
    private final BrowserContext browserContext;
    private final AntWeb web;
    private final Set<AntWebPage> models = Collections.newSetFromMap(new IdentityHashMap<>());
    private final boolean videoEnabled;
    private boolean tracing;
    private boolean failureCaptured;
    private Path outputDirectory;
    private int stepNumber;
    private int comparisons;
    private boolean finalized;
    private boolean closed;

    /** Call once before creating any pages when managing Playwright outside AntWebTest. */
    public static void registerSelectors(Playwright playwright) {
        OrderedXPath.register(playwright);
    }

    public AntWebSession(Browser browser, AntWebConfig config) {
        this(browser, config, null);
    }

    public AntWebSession(Browser browser, AntWebConfig config, String storageState) {
        this(browser, config, storageState, false);
    }

    public AntWebSession(Browser browser, AntWebConfig config, String storageState, boolean video) {
        this(browser, config, storageState, video, true);
    }

    public AntWebSession(Browser browser, AntWebConfig config, String storageState, boolean video, boolean traceOnFailure) {
        this.config = config;
        this.videoEnabled = video;
        Browser.NewContextOptions options = new Browser.NewContextOptions();
        if (video) {
            try {
                options.setRecordVideoDir(artifactDirectory("video").toAbsolutePath());
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        }
        if (storageState != null) options.setStorageState(storageState);
        if (!config.baseUrl().isBlank()) {
            options.setBaseURL(config.baseUrl());
        }
        browserContext = browser.newContext(options);
        try {
            browserContext.setDefaultTimeout(config.actionTimeout().toMillis());
            browserContext.setDefaultNavigationTimeout(config.navigationTimeout().toMillis());
            if (config.captureOnFailure() && traceOnFailure) {
                browserContext.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
                tracing = true;
            }
            web = new AntWeb(new AntWebContext(this, newPage()));
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (RuntimeException | Error cleanupError) {
                failure.addSuppressed(cleanupError);
            }
            throw failure;
        }
    }

    public AntWeb web() {
        requireOpen();
        return web;
    }

    public void injectPages(Object testInstance) {
        for (Class<?> type = testInstance.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && AntWebPage.class.isAssignableFrom(field.getType())) {
                    AntWebPage model = readPage(testInstance, field);
                    if (model != null) {
                        bind(model, web.context().page());
                    }
                }
            }
        }
    }

    public Optional<Path> captureFailure(String testName) throws IOException {
        requireOpen();
        if (!config.captureOnFailure() || failureCaptured) {
            return Optional.empty();
        }

        Path output = artifactDirectory(testName);
        failureCaptured = true;
        try {
            openPage().ifPresent(page -> screenshot(page, output));
        } catch (RuntimeException | Error screenshotFailure) {
            try {
                stopTrace(output.resolve("trace.zip"));
            } catch (RuntimeException | Error traceFailure) {
                screenshotFailure.addSuppressed(traceFailure);
            }
            throw screenshotFailure;
        }
        stopTrace(output.resolve("trace.zip"));
        return Optional.of(output.toAbsolutePath());
    }

    public Optional<Path> captureSuccess(String testName) throws IOException {
        requireOpen();
        if (!config.captureOnSuccess()) {
            return Optional.empty();
        }
        Optional<Page> page = openPage();
        if (page.isEmpty()) {
            return Optional.empty();
        }
        Path output = artifactDirectory(testName);
        screenshot(page.orElseThrow(), output);
        return Optional.of(output.toAbsolutePath());
    }

    private Optional<Page> openPage() {
        if (browserContext.pages().stream().noneMatch(page -> !page.isClosed())) return Optional.empty();
        return Optional.of(web.context().page().playwrightPage());
    }

    public Optional<Path> captureStep(String testName) throws IOException {
        requireOpen();
        var tab = openPage();
        if (tab.isEmpty()) return Optional.empty();
        Page page = tab.get();
        Path path = artifactDirectory(testName).resolve("step-%03d.png".formatted(++stepNumber));
        capture(page, path);
        return Optional.of(path.toAbsolutePath());
    }

    private Path artifactDirectory(String testName) throws IOException {
        if (outputDirectory != null) return outputDirectory;
        Path root = Files.createDirectories(Path.of("target", "ant-artifacts"));
        String prefix = testName.replaceAll("[^a-zA-Z0-9._-]", "_");
        outputDirectory = Files.createTempDirectory(root, prefix + "-");
        return outputDirectory;
    }

    private static void screenshot(Page page, Path output) {
        capture(page, output.resolve("screenshot.png"));
    }

    void verifyVisual(Path baseline, double tolerance) {
        requireOpen();
        ant.core.AntCore.run(ant.event.AntEvent.Kind.ASSERT, "verifyVisual", "viewport", () -> {
            try {
                var page = web.context().page().playwrightPage();
                var folder = artifactDirectory("visual").resolve("visual-%03d".formatted(++comparisons));
                AntVisual.compare(baseline, capture(page, folder.resolve("actual.png")), tolerance, folder);
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
    }

    public Optional<Path> finalizedArtifacts() {
        return finalized && (comparisons > 0 || videoEnabled) ? Optional.of(outputDirectory.toAbsolutePath())
                : Optional.empty();
    }

    private static byte[] capture(Page page, Path path) {
        return page.screenshot(new Page.ScreenshotOptions().setPath(path)
                .setMask(page.frames().stream()
                        .map(frame -> frame.locator("input[type=password], [data-ant-mask]")).toList()));
    }

    AntWebConfig config() {
        return config;
    }

    AntPage newPage() {
        requireOpen();
        return new AntPage(browserContext.newPage(), this);
    }

    BrowserContext playwrightContext() {
        requireOpen();
        return browserContext;
    }

    void bind(AntWebPage model, AntPage page) {
        requireOpen();
        if (models.contains(model)) {
            return;
        }
        PageBinding binding = new PageBinding(page, model);
        model.attach(binding);
        try {
            ModelBinder.inject(model, new WebScope(binding::page, config.assertionTimeout()));
            models.add(model);
        } catch (RuntimeException | Error failure) {
            model.detach();
            throw failure;
        }
    }

    void requireOpen() {
        if (closed) {
            throw new IllegalStateException("The Ant Web session has already closed.");
        }
        if (thread != Thread.currentThread()) {
            throw new IllegalStateException("Use the Ant Web session on the test thread that created it.");
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        requireOpen();
        closed = true;
        models.forEach(AntWebPage::detach);
        models.clear();
        try (browserContext) {
            stopTrace(null);
        }
        finalized = true;
    }

    private void stopTrace(Path output) {
        if (tracing) {
            tracing = false;
            if (output == null) {
                browserContext.tracing().stop();
            } else {
                browserContext.tracing().stop(new Tracing.StopOptions().setPath(output));
            }
        }
    }

    private static AntWebPage readPage(Object testInstance, Field field) {
        try {
            if (field.trySetAccessible()) {
                return (AntWebPage) field.get(testInstance);
            }
        } catch (IllegalAccessException failure) {
            throw new IllegalArgumentException("Cannot read test page field " + field, failure);
        }
        throw new IllegalArgumentException("Cannot read test page field " + field);
    }
}
