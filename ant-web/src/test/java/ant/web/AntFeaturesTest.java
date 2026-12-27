package ant.web;

import ant.assertions.AntSoftAssert;
import ant.data.AntData;
import ant.data.AntMapData;
import ant.junit.AntRetry;
import ant.junit.AntTest;
import ant.test.AntWebTest;
import ant.wait.AntWait;
import ant.report.AntReport;
import ant.event.AntEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import com.microsoft.playwright.BrowserContext;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.opentest4j.MultipleFailuresError;

import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

class AntFeaturesTest {
    @Test
    void retriesPerRowAndAggregatesSoftFailures() {
        var summary = new SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request().selectors(selectClass(Probe.class)).build();
        LauncherFactory.create().execute(request, summary);
        var result = summary.getSummary();
        int engines = Probe.engines.size();
        assertTrue(engines > 0);
        assertEquals(3 * engines, result.getTestsSucceededCount(), result.getFailures().toString());
        assertEquals(3 * engines, result.getTestsAbortedCount());
        assertEquals(2 * engines, result.getTestsFailedCount());
        assertEquals(4 * engines, Probe.contexts.size());
        assertEquals(engines, Probe.continued.get());
        assertTrue(result.getFailures().stream().anyMatch(f -> f.getException() instanceof MultipleFailuresError e
                && e.getFailures().size() == 2));
        assertTrue(result.getFailures().stream().anyMatch(f -> f.getException() instanceof SocketTimeoutException));
    }

    static class Probe extends AntWebTest {
        static final Set<BrowserContext> contexts = new HashSet<>();
        static final AtomicInteger continued = new AtomicInteger();
        static final Set<String> engines = new HashSet<>();
        static final Map<String,String> identifiers = new HashMap<>();

        @AntTest @AntRetry(maxRetries = 1, delayMillis = 0) @AntData("data/dynamic.json")
        void retryKeepsData() throws SocketTimeoutException {
            assertFalse(ant.data.AntDataContext.contains("attempt"));
            ant.data.AntDataContext.put("attempt", 1);
            String browser = web().context().playwrightContext().browser().browserType().name();
            String id = AntMapData.mapData("#id");
            String original = identifiers.putIfAbsent(browser, id);
            if (original == null) throw new SocketTimeoutException("retry dynamic data");
            assertEquals(original, id);
            assertEquals(identifiers.size(), new HashSet<>(identifiers.values()).size());
        }

        @AntTest @AntRetry(maxRetries = 1, delayMillis = 0) @AntData("data/login-cases.json")
        void retryOnceForFirstRow() throws SocketTimeoutException {
            assertTrue(contexts.add(web().context().playwrightContext()));
            String status = AntMapData.mapData("#status");
            String engine = web().context().playwrightContext().browser().browserType().name();
            if (status.equals("200") && engines.add(engine)) throw new SocketTimeoutException("transient");
        }

        @AntTest @AntRetry(maxRetries = 1, delayMillis = 0) @AntData("data/login.json")
        void exhaustRetries() throws SocketTimeoutException {
            throw new SocketTimeoutException("persistent");
        }

        @AntTest @AntRetry(maxRetries = 2) @AntData("data/login.json")
        void soft() {
            assertTrue(contexts.add(web().context().playwrightContext()));
            AntSoftAssert.verifyTrue(false, "first");
            AntSoftAssert.verifyEquals(1, 2, "second");
            continued.incrementAndGet();
        }
    }

    static final class Items extends AntWebPage {
        @WebElement("button") AntWebElements buttons;
        @WebElement("input") AntWebElements fields;
    }

    static class ListCase extends AntWebTest {
        final Items items = new Items();

        @Test @AntData("data/public-page.json")
        void filtersOfflineReport(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
            try (var previous = new AntReport(directory.toString())) {
                previous.begin("b", "Example", "logout", "demo", "", 1);
                previous.begin("a", "Example", "login", "demo", "", 1);
            }
            try (var report = new AntReport(directory.toString())) {
                var run = report.begin("a", "Example", "login", "demo", "<script>unsafe</script>", 1);
                run.accept(new AntEvent(Instant.now(), "a", AntEvent.Kind.TEST, "run", "",
                        AntEvent.Status.FAIL, Duration.ofSeconds(1), "Timeout"));
                var retry = report.begin("a", "Example", "login", "demo", "recovered", 2);
                retry.accept(new AntEvent(Instant.now(), "a", AntEvent.Kind.TEST, "run", "",
                        AntEvent.Status.PASS, Duration.ofSeconds(1), ""));
                report.begin("b", "Example", "logout", "demo", "<script>unsafe</script>", 1);
            }
            var page = web().context().page().playwrightPage();
            page.navigate(directory.resolve("index.html").toUri().toString());
            assertEquals(2, page.locator("details").count());
            assertEquals("en", page.locator("html").getAttribute("lang"));
            assertEquals("Test Run Report", page.locator("h1").innerText());
            assertTrue(page.locator("#outcome-legend [data-outcome=FIRST_PASS]").isDisabled());
            assertFalse(page.locator("#failure-chart").isVisible());
            var recovered = page.locator("#outcome-legend [data-outcome=RECOVERED]");
            assertEquals("1", recovered.locator("strong").innerText());
            recovered.press("Enter");
            assertEquals(1, page.locator("details[data-flaky=true]:visible").count());
            page.locator("#flaky").press("Space");
            page.locator("#status").selectOption("");
            assertEquals(2, page.locator("details").first().locator("h3").count());
            assertEquals(0, page.locator("details script").count());
            assertEquals(2, page.locator(".bar").count());
            assertTrue(page.locator(".bar").last().innerText().contains("50%"));
            page.locator("#retry").click();
            assertEquals(1, page.locator("details:visible").count());
            page.locator("#retry").click();
            page.locator("#slow").click();
            assertEquals("2000", page.locator("details").first().getAttribute("data-ms"));
            page.locator("#status").selectOption("PASS");
            assertEquals(1, page.locator("details:visible").count());
            page.locator("input").fill("logout");
            assertTrue(page.locator("#empty").isVisible());
            page.locator("#status").selectOption("FAIL");
            assertEquals(1, page.locator("details:visible").count());
            page.locator("#status").selectOption("PASS");
            page.locator(".failure-list .case-link").click();
            assertEquals(2, page.locator("details:visible").count());
            assertEquals(true, page.locator("details[data-status=FAIL][open] > summary")
                    .evaluate("el => el === document.activeElement"));
        }

        @Test @AntData("data/public-page.json")
        void liveCollection() {
            var page = web().context().page().playwrightPage();
            page.setContent("<button>Test 1</button><button>Test (1)+</button><button hidden>Other</button><input value='a'>");
            var buttons = items.buttons;
            assertTrue(AntWait.toHaveCount(buttons, 3));
            assertEquals(2, buttons.filterVisible().size());
            assertEquals(2, buttons.filterByText("Test").size());
            assertEquals(List.of("a"), items.fields.getAllValues());
            var selected = buttons.findByText("Test (1)+");
            assertEquals("Test (1)+", selected.getText());
            page.setContent("<button onclick='this.remove()'>Test (1)+</button><button>B</button>");
            selected.clickElement();
            assertEquals(List.of("B"), buttons.getAllTexts());
            assertThrows(IndexOutOfBoundsException.class, () -> buttons.get(-1));
        }
    }

    @Test void resolvesLiveCollections() {
        var summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request().selectors(selectClass(ListCase.class)).build(), summary);
        if (!summary.getSummary().getFailures().isEmpty()) fail(summary.getSummary().getFailures().getFirst().getException());
        assertEquals(2, summary.getSummary().getTestsSucceededCount());
    }
}
