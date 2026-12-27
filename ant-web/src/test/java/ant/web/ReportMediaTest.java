package ant.web;

import ant.config.AntConfig;
import ant.core.AntCore;
import ant.data.AntData;
import ant.event.AntEvent;
import ant.junit.AntRetry;
import ant.junit.AntTest;
import ant.report.AntReport;
import ant.test.AntWebTest;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.opentest4j.AssertionFailedError;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

@Isolated
class ReportMediaTest {
    @Test void filtersFinalFailuresByType(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        try (var report = new AntReport(dir.toString())) {
            var assertion = report.begin("assertion", "Orders", "Wrong order status", "demo", "CHROMIUM", "", 1);
            assertion.accept(new AntEvent(Instant.now(), "assertion", AntEvent.Kind.TEST, "run", "demo",
                    AntEvent.Status.FAIL, Duration.ofSeconds(2), "AssertionFailedError"));
            var timeout = report.begin("timeout", "Orders", "Order lookup timed out", "demo", "CHROMIUM", "", 1);
            timeout.accept(new AntEvent(Instant.now(), "timeout", AntEvent.Kind.TEST, "run", "demo",
                    AntEvent.Status.FAIL, Duration.ofSeconds(4), "SocketTimeoutException"));
        }
        try (var playwright = Playwright.create(); var browser = playwright.chromium().launch()) {
            var page = browser.newPage();
            page.context().setOffline(true);
            page.navigate(dir.resolve("index.html").toUri().toString());
            assertEquals(2, page.locator("#failure-type-bars button").count());
            page.locator("#failure-type-bars button").filter(new Locator.FilterOptions()
                    .setHasText("AssertionFailedError")).press("Enter");
            assertEquals("AssertionFailedError", page.locator("#error-type").inputValue());
            assertEquals(1, page.locator("details:visible").count());
            assertTrue(page.locator("details[data-error=AssertionFailedError]").isVisible());
            page.locator("#slowest-cases a").first().click();
            assertTrue(page.locator("details[data-error=SocketTimeoutException][open]").isVisible());
        }
    }

    static class Probe extends AntWebTest {
        static Path baseline;
        static final HashSet<String> seen = new HashSet<>();

        void render(String color) {
            var page = web().context().page().playwrightPage();
            page.setViewportSize(320, 200);
            page.setContent("<body style='background:" + color + "'></body>");
        }

        @AntTest @AntRetry(maxRetries = 1) @AntData("data/public-page.json")
        void recovered() throws Throwable {
            render("white");
            AntCore.step("Check viewport", () -> {
                web().context().verifyVisual(baseline, 0);
                return null;
            });
            if (seen.add(web().context().playwrightContext().browser().browserType().name())) {
                throw new SocketTimeoutException("MARK_PRIVATE");
            }
        }

        @Test @AntData("data/public-page.json")
        void mismatch() {
            render("#155798");
            web().context().verifyVisual(baseline, 0.01);
        }

        @Test @AntData("data/public-page.json")
        void missing() {
            render("white");
            web().context().verifyVisual(baseline.resolveSibling("missing.png"), 0);
        }
    }

    @Test void parallelRootsKeepTheirOwnRows(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        java.util.stream.IntStream.range(0, 4).parallel().forEach(i -> {
            try (var report = new ant.report.AntReport(dir.toString())) {
                for (String platform : java.util.List.of("CHROMIUM", "FIREFOX")) {
                    for (String row : java.util.List.of("north", "south")) {
                        report.begin("shared/" + row, "suite", "unique-case-" + i, "demo", platform, row, 1);
                    }
                }
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
        try (var files = Files.list(dir)) {
            var runs = files.filter(f -> f.getFileName().toString().startsWith("run-")).toList();
            assertEquals(4, runs.size());
            for (var run : runs) {
                String html = Files.readString(run);
                assertEquals(4, html.split("<details ", -1).length - 1);
                assertEquals(1, java.util.stream.IntStream.range(0, 4)
                        .filter(i -> html.contains("unique-case-" + i)).count());
            }
        }
    }

    @Test void rendersFinalizedEvidence() throws Exception {
        var dir = Files.createTempDirectory(Files.createDirectories(Path.of("target")), "report-demo-").toAbsolutePath();
        Probe.baseline = dir.resolve("baseline.png");
        var white = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        var graphics = white.createGraphics();
        graphics.setColor(java.awt.Color.WHITE);
        graphics.fillRect(0, 0, 320, 200);
        graphics.dispose();
        ImageIO.write(white, "png", Probe.baseline.toFile());
        byte[] original = Files.readAllBytes(Probe.baseline);
        white.setRGB(0, 0, 0);
        var bytes = new java.io.ByteArrayOutputStream();
        ImageIO.write(white, "png", bytes);
        AntVisual.compare(Probe.baseline, bytes.toByteArray(), 0.001, dir);
        assertThrows(AssertionFailedError.class, () -> AntVisual.compare(Probe.baseline, bytes.toByteArray(), 0, dir));
        assertThrows(IllegalArgumentException.class, () -> AntVisual.compare(Probe.baseline, original, Double.NaN, dir));

        Probe.seen.clear();
        var listener = new SummaryGeneratingListener();
        String key = "ant.report.directory";
        String previous = System.setProperty(key, dir.toString());
        try {
            LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request()
                    .selectors(selectClass(Probe.class)).build(), listener);
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
        }
        var result = listener.getSummary();
        assertEquals(2, result.getTestsFailedCount());
        assertTrue(result.getFailures().stream().allMatch(f -> f.getException() instanceof AssertionFailedError));
        int engines = Probe.seen.size();
        assertTrue(engines > 0);
        assertEquals(engines, result.getTestsAbortedCount());
        assertEquals(engines, result.getTestsSucceededCount());
        assertArrayEquals(original, Files.readAllBytes(Probe.baseline));
        assertFalse(Files.exists(dir.resolve("missing.png")));
        var report = dir.resolve("index.html");
        assertFalse(Files.readString(report).contains("MARK_PRIVATE"));
        try (var playwright = Playwright.create(); var browser = playwright.chromium().launch()) {
            var page = browser.newPage();
            page.navigate(report.toUri().toString());
            assertEquals(engines + 2, page.locator("details").count());
            assertEquals(engines, page.locator("details[data-flaky=true]").count());
            int attempts = 2 + engines * 2;
            int videos = AntConfig.load(getClass()).getBoolean("ant.video", false) ? attempts : 0;
            assertEquals(videos, page.locator("h3 a[href$='.webm']").count());
            assertEquals(attempts - 1, page.locator("h3 a[href$='diff.png']").count());
            var folders = new HashSet<Path>();
            for (var link : page.locator("details a").all()) {
                var path = Path.of(URI.create((String) link.evaluate("a => a.href")));
                assertTrue(Files.size(path) > 0);
                if (path.endsWith("actual.png")) assertTrue(folders.add(path.getParent().getParent()));
            }
            assertEquals(attempts, folders.size());
            page.setViewportSize(360, 740);
            page.locator("#flaky").press("Enter");
            assertEquals(engines, page.locator("details:visible").count());
            page.locator("summary:visible").first().press("Enter");
            assertEquals(2, page.locator("details:visible[open] h3").count());
            assertEquals(true, page.evaluate("document.documentElement.scrollWidth <= innerWidth"));
            assertTrue(page.locator("details[open]:visible .event").first().innerText().contains("ms"));
            var timeline = page.locator("details[open]:visible .timeline-toggle").last();
            assertEquals("false", timeline.getAttribute("aria-expanded"));
            timeline.press("Enter");
            assertEquals("true", timeline.getAttribute("aria-expanded"));
            page.locator("#flaky").press("Space");
            page.locator("#status").selectOption("FAIL");
            assertEquals(2, page.locator("details:visible").count());
            page.locator("#status").selectOption("");
            String platform = page.locator("#platform option").nth(1).getAttribute("value");
            page.locator("#platform").selectOption(platform);
            assertEquals(page.locator("details[data-platform='" + platform + "']").count(),
                    page.locator("details:visible").count());
        }
    }
}
