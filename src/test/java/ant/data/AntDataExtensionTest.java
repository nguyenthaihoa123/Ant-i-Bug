package ant.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static ant.data.AntMapData.mapData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

class AntDataExtensionTest {
    @Test
    void loadsTheJsonDeclaredOnEachCase() {
        TestExecutionSummary summary = runCases(CasesWithData.class);

        assertEquals(2, summary.getTestsSucceededCount(), () -> summary.getFailures().toString());
        assertThrows(IllegalStateException.class, () -> mapData("#email"));
    }

    @Test
    void rejectsCasesWithoutTheDataAnnotation() {
        assertConfigurationFailure(MissingAnnotationCase.class, "requires @AntData");
    }

    @Test
    void rejectsMissingJsonResources() {
        assertConfigurationFailure(MissingResourceCase.class, "/data/missing.json");
    }

    @Test
    void rejectsJsonThatIsNotAnObject() {
        assertConfigurationFailure(InvalidResourceCase.class, "must be an object");
    }

    @Test
    void clearsDataWhenUserSetupFails() {
        TestExecutionSummary summary = runCases(FailingSetupCase.class);

        assertEquals(1, summary.getTestsFailedCount());
        assertEquals("deliberate setup failure", summary.getFailures().getFirst().getException().getMessage());
        assertThrows(IllegalStateException.class, () -> mapData("#email"));
    }

    @Test
    void keepsConcurrentCasesOnTheirOwnData() {
        var listener = new SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(ConcurrentCases.class))
                .configurationParameter("junit.jupiter.execution.parallel.enabled", "true")
                .configurationParameter("junit.jupiter.execution.parallel.mode.default", "concurrent")
                .configurationParameter("junit.jupiter.execution.parallel.config.strategy", "fixed")
                .configurationParameter("junit.jupiter.execution.parallel.config.fixed.parallelism", "2")
                .build();

        LauncherFactory.create().execute(request, listener);

        TestExecutionSummary summary = listener.getSummary();
        assertEquals(2, summary.getTestsSucceededCount(), () -> summary.getFailures().toString());
    }

    private static void assertConfigurationFailure(Class<?> fixture, String expectedMessage) {
        TestExecutionSummary summary = runCases(fixture);

        assertEquals(1, summary.getTestsFailedCount());
        var failure = summary.getFailures().getFirst().getException();
        assertInstanceOf(ExtensionConfigurationException.class, failure);
        assertTrue(failure.getMessage().contains(expectedMessage), failure::getMessage);
        assertThrows(IllegalStateException.class, () -> mapData("#email"));
    }

    private static TestExecutionSummary runCases(Class<?> fixture) {
        var listener = new SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request().selectors(selectClass(fixture)).build();
        LauncherFactory.create().execute(request, listener);
        return listener.getSummary();
    }

    @ExtendWith(AntDataExtension.class)
    static class CasesWithData {
        private String emailInSetup;

        @BeforeEach
        void readEmailInSetup() {
            emailInSetup = mapData("#email");
        }

        @AfterEach
        void readEmailInTeardown() {
            assertEquals(emailInSetup, mapData("#email"));
        }

        @Test
        @AntData("data/login.json")
        void readsLoginData() {
            assertEquals("camper@example.com", emailInSetup);
            assertEquals("demo-password", mapData("#password"));
            assertThrows(IllegalArgumentException.class, () -> mapData("email"));
            assertThrows(IllegalArgumentException.class, () -> mapData("#missing"));
        }

        @Test
        @AntData("/data/alternate.json")
        void readsOnlyScalarValuesFromTheSelectedFile() {
            assertEquals("alternate@example.test", emailInSetup);
            assertEquals("Đà Nẵng", mapData("#city"));
            assertEquals("2", mapData("#attempts"));
            assertEquals("true", mapData("#active"));
            assertThrows(IllegalArgumentException.class, () -> mapData("#empty"));
            assertThrows(IllegalArgumentException.class, () -> mapData("#roles"));
            assertThrows(IllegalArgumentException.class, () -> mapData("#password"));
        }
    }

    @ExtendWith(AntDataExtension.class)
    static class MissingAnnotationCase {
        @Test
        void withoutData() {
            fail("The case should be rejected before invocation.");
        }
    }

    @ExtendWith(AntDataExtension.class)
    static class MissingResourceCase {
        @Test
        @AntData("data/missing.json")
        void withMissingResource() {
            fail("The case should be rejected before invocation.");
        }
    }

    @ExtendWith(AntDataExtension.class)
    static class InvalidResourceCase {
        @Test
        @AntData("data/array.json")
        void withInvalidResource() {
            fail("The case should be rejected before invocation.");
        }
    }

    @ExtendWith(AntDataExtension.class)
    static class FailingSetupCase {
        @BeforeEach
        void failAfterReadingData() {
            assertEquals("camper@example.com", mapData("#email"));
            throw new IllegalStateException("deliberate setup failure");
        }

        @Test
        @AntData("data/login.json")
        void withFailingSetup() {
            fail("The case should be rejected before invocation.");
        }
    }

    @ExtendWith(AntDataExtension.class)
    static class ConcurrentCases {
        private static final CyclicBarrier BOTH_CASES_RUNNING = new CyclicBarrier(2);

        @Test
        @AntData("data/login.json")
        void firstCase() throws Exception {
            BOTH_CASES_RUNNING.await(10, TimeUnit.SECONDS);
            assertEquals("camper@example.com", mapData("#email"));
        }

        @Test
        @AntData("data/alternate.json")
        void secondCase() throws Exception {
            BOTH_CASES_RUNNING.await(10, TimeUnit.SECONDS);
            assertEquals("alternate@example.test", mapData("#email"));
        }
    }
}
