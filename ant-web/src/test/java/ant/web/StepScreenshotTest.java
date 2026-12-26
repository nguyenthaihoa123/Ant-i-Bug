package ant.web;

import ant.config.AntConfig;
import ant.core.AntStep;
import ant.data.AntData;
import ant.test.AntWebTest;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.reporting.ReportEntry;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

class StepScreenshotTest {
    static class Steps extends AntWebPage {
        @AntStep("Outer")
        void outer() {
            page().playwrightPage().setContent("<h1>Nested step</h1><input type=password value=demo>");
            inner();
        }
        @AntStep("Inner")
        void inner() { page().playwrightPage().locator("h1").isVisible(); }

        @AntStep("Failed")
        void failed() { throw new AssertionError("Original error"); }
    }

    static class Probe extends AntWebTest {
        final Steps steps = new Steps();
        @Test @AntData("data/public-page.json")
        void exerciseSteps() {
            steps.outer();
            steps.outer();
            steps.failed();
        }
    }

    @Test void attachesEveryCompletedStepAndPreservesFailure() throws Exception {
        var files = new ArrayList<Path>();
        var summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request().selectors(selectClass(Probe.class)).build(),
                summary, new TestExecutionListener() {
                    @Override public void reportingEntryPublished(TestIdentifier test, ReportEntry entry) {
                        String path = entry.getKeyValuePairs().get("Ant step screenshot");
                        if (path != null) files.add(Path.of(path));
                    }
                });
        assertEquals(1, summary.getSummary().getTestsFailedCount());
        assertEquals("Original error", summary.getSummary().getFailures().getFirst().getException().getMessage());
        boolean enabled = AntConfig.load(getClass()).getBoolean("ant.captureOnStep", false);
        assertEquals(enabled ? 5 : 0, files.size());
        for (int i = 0; i < files.size(); i++) {
            assertEquals("step-%03d.png".formatted(i + 1), files.get(i).getFileName().toString());
            assertTrue(Files.size(files.get(i)) > 0);
        }
    }
}
