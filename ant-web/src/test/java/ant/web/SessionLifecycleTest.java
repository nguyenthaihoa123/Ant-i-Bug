package ant.web;

import ant.config.AntWebConfig;
import ant.core.AntCore;
import ant.data.AntData;
import ant.junit.AntSession;
import ant.test.AntWebTest;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Tracing;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

@org.junit.jupiter.api.parallel.Isolated
class SessionLifecycleTest {
    static class RetryInput extends AntWebTest {
        static final java.util.List<ant.event.AntEvent> events = new java.util.ArrayList<>();
        static final java.util.Set<String> browsers = new java.util.HashSet<>();

        @ant.junit.AntTest @ant.junit.AntRetry(maxRetries = 1, delayMillis = 0)
        @AntData("data/public-page.json")
        void enterValue() throws java.net.SocketTimeoutException {
            var page = web().context().page().playwrightPage();
            page.setContent("<input type=password>");
            AntCore.events().subscribe(events::add);
            new AntWebElement(page.locator("input")).inputValue("MARK_PRIVATE");
            ant.logger.AntLogger.info("cookie=MARK_COOKIE");
            AntCore.locatorEvent("lookup", "field", "token=MARK_TOKEN", true);
            if (browsers.add(page.context().browser().browserType().name())) {
                throw new java.net.SocketTimeoutException("MARK_TIMEOUT");
            }
        }
    }

    @Test
    void protectsInputDuringBrowserRetry(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        RetryInput.events.clear();
        RetryInput.browsers.clear();
        var summary = new SummaryGeneratingListener();
        var original = System.out;
        var output = new java.io.ByteArrayOutputStream();
        String key = "ant.report.directory";
        String prior = System.setProperty(key, dir.toString());
        try (var console = new java.io.PrintStream(output)) {
            System.setOut(console);
            LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(RetryInput.class)).build(), summary);
        } finally {
            System.setOut(original);
            if (prior == null) System.clearProperty(key);
            else System.setProperty(key, prior);
        }
        int count = RetryInput.browsers.size();
        assertTrue(count > 0);
        assertEquals(count, summary.getSummary().getTestsAbortedCount());
        assertEquals(count, summary.getSummary().getTestsSucceededCount());
        assertEquals(count * 2L, RetryInput.events.stream()
                .filter(e -> e.kind() == ant.event.AntEvent.Kind.TEST).count());
        assertFalse(RetryInput.events.toString().contains("MARK_"));
        assertFalse(output.toString().contains("MARK_"));
        if (ant.config.AntConfig.load(getClass()).getBoolean("ant.report.enabled", true)) {
            String html = java.nio.file.Files.readString(dir.resolve("index.html"));
            assertTrue(html.contains("SocketTimeoutException"));
            assertFalse(html.contains("MARK_"));
        }
    }

    @AntSession("unused")
    static class InvalidSettings extends AntWebTest {
        @Test @AntData("data/public-page.json")
        void probe() { fail("Invalid settings reached the body"); }
    }

    @Test
    void rejectsInvalidSettingsWithoutLeakingValuesOrScopes() {
        for (String key : new String[]{"ant.browser", "ant.baseUrl", "ant.session.ttlMs", "ant.captureOnStep"}) {
            String prior = System.setProperty(key, "MARK_INVALID value");
            try {
                var summary = new SummaryGeneratingListener();
                LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request()
                        .selectors(selectClass(InvalidSettings.class)).build(), summary);
                assertEquals(1, summary.getSummary().getTestsFailedCount());
                var error = summary.getSummary().getFailures().getFirst().getException();
                assertInstanceOf(IllegalArgumentException.class, error);
                assertTrue(error.getMessage().contains(key));
                assertFalse(error.getMessage().contains("MARK_INVALID"));
                assertNull(error.getCause());
                assertThrows(IllegalStateException.class, AntCore::events);
            } finally {
                if (prior == null) System.clearProperty(key);
                else System.setProperty(key, prior);
            }
        }
    }

    @Test
    void keepsSetupFailureAndBothCleanupErrors() {
        var setup = new IllegalStateException("page");
        var stop = new IllegalStateException("trace");
        var close = new IllegalStateException("context");
        var tracing = stub(Tracing.class, method -> {
            if (method.equals("stop")) throw stop;
            return null;
        });
        var context = stub(BrowserContext.class, method -> switch (method) {
            case "tracing" -> tracing;
            case "newPage" -> throw setup;
            case "close" -> throw close;
            default -> null;
        });
        var browser = stub(Browser.class, method -> context);
        var timeout = Duration.ofSeconds(1);
        var config = new AntWebConfig("", true, timeout, timeout, timeout, true);
        assertSame(setup, assertThrows(IllegalStateException.class, () -> new AntWebSession(browser, config)));
        assertArrayEquals(new Throwable[]{stop}, setup.getSuppressed());
        assertArrayEquals(new Throwable[]{close}, stop.getSuppressed());
    }

    private static <T> T stub(Class<T> type, Function<String, Object> handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> handler.apply(method.getName())));
    }
}
