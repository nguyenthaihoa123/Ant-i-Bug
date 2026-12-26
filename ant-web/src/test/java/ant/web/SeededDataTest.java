package ant.web;

import ant.data.AntData;
import ant.data.AntDataContext;
import ant.data.AntMapData;
import ant.junit.AntRetry;
import ant.junit.AntTest;
import ant.test.AntWebTest;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import java.net.SocketTimeoutException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

class SeededDataTest {
    static class Probe extends AntWebTest {
        static final Map<String, String> ids = new HashMap<>();

        @AntTest @AntRetry(maxRetries = 1, delayMillis = 0)
        @AntData(value = "data/orders.csv", mapping = "Case=caseName", cases = {"north", "south"}, seed = 42)
        void retry() throws SocketTimeoutException {
            assertFalse(AntDataContext.contains("attempt"));
            AntDataContext.put("attempt", 1);
            String browser = web().context().playwrightContext().browser().browserType().name();
            String key = browser + "/" + AntMapData.mapData("#caseName");
            String id = AntMapData.mapData("#id");
            String first = ids.putIfAbsent(key, id);
            if (first == null) throw new SocketTimeoutException("synthetic retry");
            assertEquals(first, id);
        }
    }

    private Map<String, String> runCases() {
        Probe.ids.clear();
        var summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(Probe.class)).build(), summary);
        var result = summary.getSummary();
        if (!result.getFailures().isEmpty()) fail(result.getFailures().getFirst().getException());
        assertTrue(Probe.ids.size() >= 2);
        assertEquals(Probe.ids.size(), result.getTestsAbortedCount());
        assertEquals(Probe.ids.size(), result.getTestsSucceededCount());
        assertEquals(Probe.ids.size(), new HashSet<>(Probe.ids.values()).size());
        return Map.copyOf(Probe.ids);
    }

    @Test void replaysAcrossLaunches() {
        assertEquals(runCases(), runCases());
    }
}
