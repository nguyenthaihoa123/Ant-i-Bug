package ant.web;

import ant.core.AntCore;
import ant.data.AntData;
import ant.data.AntMapData;
import ant.junit.AntSession;
import ant.test.AntWebTest;
import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

class ParallelSessionTest {
    private static final AtomicInteger logins = new AtomicInteger();
    private static final AtomicInteger revokedLogins = new AtomicInteger();
    private static final CyclicBarrier both = new CyclicBarrier(2);

    static class Profile implements AntWebFixture {
        public void install(AntWebContext context) {}

        @Override public Map<String, AntSessionValidator> sessionValidators() {
            return Map.of("revoked-test", context -> false);
        }

        public Map<String, Consumer<AntWebContext>> sessions() {
            return Map.of("revoked-test", context -> revokedLogins.incrementAndGet(), "parallel-test", context -> {
                logins.incrementAndGet();
                context.page().open("https://ant-login.test/login");
                context.page().playwrightPage().evaluate("localStorage.setItem('profile', 'ready')");
            });
        }
    }

    @AntSession("parallel-test")
    abstract static class SharedProfile extends AntWebTest {
        void check(String key) throws Exception {
            var tab = web().context().page();
            tab.open("https://ant-login.test/login");
            var page = tab.playwrightPage();
            assertEquals("ready", page.evaluate("localStorage.getItem('profile')"));
            page.evaluate("key => localStorage.setItem('test', key)", key);
            var targets = new java.util.ArrayList<String>();
            try (var listener = AntCore.events().subscribe(event -> targets.add(event.target()))) {
                AntCore.data().put("worker", key);
                both.await(30, TimeUnit.SECONDS);
                AntCore.locatorEvent("check", key, "ready", true);
                both.await(30, TimeUnit.SECONDS);
                assertEquals(key, AntCore.data().get("worker"));
                assertEquals(java.util.List.of(key + " ready"), targets);
            }
            assertEquals(key, page.evaluate("localStorage.getItem('test')"));
            assertFalse(AntMapData.mapData(key).isBlank());
        }
    }

    static class First extends SharedProfile {
        @Test @AntData("data/login.json") void first() throws Exception { check("#email"); }
    }

    static class Second extends SharedProfile {
        @Test @AntData("data/public-page.json") void second() throws Exception { check("#heading"); }
    }

    @AntSession("revoked-test")
    static class Revoked extends AntWebTest {
        @Test @AntData("data/public-page.json") void first() { assertNotNull(web()); }
        @Test @AntData("data/public-page.json") void second() { assertNotNull(web()); }
    }

    @Test void renewsRejectedSessionBeforeTtl() {
        revokedLogins.set(0);
        var summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(Revoked.class)).build(), summary);
        assertEquals(2, summary.getSummary().getTestsSucceededCount());
        assertEquals(2, revokedLogins.get());
    }

    @Test void sharesOneLoginAcrossIndependentWorkers() {
        logins.set(0);
        var summary = new SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request()
                .configurationParameter("junit.jupiter.execution.parallel.enabled", "true")
                .configurationParameter("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
                .configurationParameter("junit.jupiter.execution.parallel.config.strategy", "fixed")
                .configurationParameter("junit.jupiter.execution.parallel.config.fixed.parallelism", "2")
                .selectors(selectClass(First.class), selectClass(Second.class)).build();
        LauncherFactory.create().execute(request, summary);
        if (!summary.getSummary().getFailures().isEmpty()) fail(summary.getSummary().getFailures().getFirst().getException());
        assertEquals(2, summary.getSummary().getTestsSucceededCount());
        assertEquals(1, logins.get());
    }
}
