package ant.web;

import ant.assertions.AntAssert;
import ant.config.AntWebConfig;
import ant.data.AntData;
import ant.junit.AntWebTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.platform.engine.reporting.ReportEntry;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.opentest4j.AssertionFailedError;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

class AntWebExtensionTest {
    @Test
    void requiresDataAnnotationOnAWebCase() {
        var summary = runFixture(MissingDataCase.class, new ArtifactReport());

        assertEquals(1, summary.getTestsFailedCount());
        var failure = assertInstanceOf(ExtensionConfigurationException.class,
                summary.getFailures().getFirst().getException());
        assertTrue(failure.getMessage().contains("requires @AntData"));
    }

    @Test
    void savesArtifactsAndPreservesTheOriginalFailure() throws IOException {
        ArtifactReport artifacts = new ArtifactReport();
        var summary = runFixture(FailingCase.class, artifacts);

        assertEquals(1, summary.getTestsFailedCount());
        var failure = assertInstanceOf(AssertionFailedError.class, summary.getFailures().getFirst().getException());
        assertEquals("Deliberate fixture failure", failure.getMessage());
        var config = AntWebConfig.load(FailingCase.class, "");
        if (config.captureOnFailure()) {
            assertNotNull(artifacts.output);
            assertTrue(Files.size(artifacts.output.resolve("screenshot.png")) > 0);
            Path trace = artifacts.output.resolve("trace.zip");
            boolean traceOnFailure = ant.config.AntConfig.load(FailingCase.class).getBoolean("ant.traceOnFailure", true);
            assertEquals(traceOnFailure, Files.exists(trace));
            if (traceOnFailure) assertTrue(Files.size(trace) > 0);
        } else {
            assertNull(artifacts.output);
        }
    }

    @Test
    void capturesSuccessfulCasesAccordingToConfiguration() throws IOException {
        ArtifactReport artifacts = new ArtifactReport();
        var summary = runFixture(SuccessfulCase.class, artifacts);

        assertEquals(1, summary.getTestsSucceededCount());
        if (AntWebConfig.load(SuccessfulCase.class, "").captureOnSuccess()) {
            assertNotNull(artifacts.output);
            assertTrue(Files.size(artifacts.output.resolve("screenshot.png")) > 0);
        } else {
            assertNull(artifacts.output);
        }
    }

    private static TestExecutionSummary runFixture(Class<?> fixture, ArtifactReport artifacts) {
        var listeners = new SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request().selectors(selectClass(fixture)).build();
        LauncherFactory.create().execute(request, listeners, artifacts);
        return listeners.getSummary();
    }

    private static final class ArtifactReport implements TestExecutionListener {
        private Path output;

        @Override
        public void reportingEntryPublished(TestIdentifier identifier, ReportEntry entry) {
            String path = entry.getKeyValuePairs().get("Ant Web artifacts");
            if (path != null) {
                output = Path.of(path);
            }
        }
    }

    @AntWebTest
    static class MissingDataCase {
        @Test
        void caseWithoutData() {
            fail("The test body must not run without @AntData.");
        }
    }

    @AntWebTest
    static class SuccessfulCase {
        @Test
        @AntData("data/public-page.json")
        void caseWithSuccess(AntWeb web) {
            web.context().page().playwrightPage().setContent("<h1>Ant Web success artifact</h1>");
        }
    }

    @AntWebTest
    static class FailingCase {
        @AfterEach
        void closePageDuringTeardown(AntWeb web) {
            web.context().page().playwrightPage().close();
        }

        @Test
        @AntData("data/login.json")
        void caseWithFailure(AntWeb web) {
            web.context().page().playwrightPage().setContent("<h1>Ant Web failure artifact</h1>");
            AntAssert.verifyTrue(false, "Deliberate fixture failure");
        }
    }
}
