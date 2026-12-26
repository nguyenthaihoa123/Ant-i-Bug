package ant.core;

import ant.config.AntConfig;
import ant.event.AntEvent;
import ant.logger.AntLogger;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class AntCoreTest {
    private final AntConfig config = AntConfig.load(getClass());

    @Test
    void scopesIsolateAndRestoreListeners() {
        var events = new ArrayList<AntEvent>();
        try (var outer = AntCore.start("outer", config)) {
            AntCore.events().subscribe(events::add);
            try (var inner = AntCore.start("inner", config)) {
                AntLogger.info("inner only");
                AntCore.run(AntEvent.Kind.ACTION, "click", "button", () -> {});
            }
            CompletableFuture.runAsync(() -> assertThrows(IllegalStateException.class, AntCore::events)).join();
            assertFalse(AntCore.measure(AntEvent.Kind.WAIT, "visible", "item", () -> false));
            var original = new AssertionError("secret");
            assertSame(original, assertThrows(AssertionError.class, () ->
                    AntCore.run(AntEvent.Kind.ASSERT, "verify", "item", () -> { throw original; })));
            outer.failed(original, false);
        }
        assertThrows(IllegalStateException.class, AntCore::config);
        assertEquals(3, events.size());
        assertEquals(AntEvent.Status.TIMEOUT, events.getFirst().status());
        assertEquals(AntEvent.Status.FAIL, events.getLast().status());
        assertTrue(events.stream().allMatch(e -> e.test().equals("outer")));
        assertFalse(events.toString().contains("secret"));
    }

    @Test
    void masksEventsLogsAndReportsAcrossAttempts(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Throwable {
        var events = new ArrayList<AntEvent>();
        var output = new java.io.ByteArrayOutputStream();
        var original = System.out;
        try (var console = new java.io.PrintStream(output);
             var report = new ant.report.AntReport(dir.toString())) {
            System.setOut(console);
            for (int attempt = 1; attempt <= 2; attempt++) {
                var run = report.begin("case", "suite", "test", "local", "cookie=MARK_COOKIE", attempt);
                try (var scope = AntCore.start("test password=MARK_PASSWORD", config)) {
                    AntCore.events().subscribe(events::add);
                    AntCore.events().subscribe(run::accept);
                    AntLogger.info("Authorization: Bearer MARK_AUTH");
                    AntCore.step("token=MARK_TOKEN", () -> {
                        AntCore.run(AntEvent.Kind.ACTION, "fill", "input=\"MARK_INPUT text\"", () -> {});
                        return null;
                    });
                    if (attempt == 1) {
                        var error = new AssertionError("MARK_FAILURE");
                        assertSame(error, assertThrows(AssertionError.class, () ->
                                AntCore.run(AntEvent.Kind.ACTION, "click", "button", () -> { throw error; })));
                        scope.failed(error, false);
                    }
                }
            }
        } finally {
            System.setOut(original);
        }
        String html = java.nio.file.Files.readString(dir.resolve("index.html"));
        assertTrue(html.contains("data-retry='true'"));
        assertTrue(html.contains("AssertionError"));
        assertTrue(events.toString().contains("[REDACTED]"));
        assertFalse(events.toString().contains("MARK_"));
        assertFalse(output.toString().contains("MARK_"));
        assertFalse(html.contains("MARK_"));
    }

    @Test
    void masksCompoundKeysWithoutHidingBenignFields(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        var fields = java.util.List.of("user_password=MARK_PASSWORD", "session_token=MARK_TOKEN",
                "client_secret=MARK_SECRET", "\"User_Password\" : \"MARK_QUOTED\"",
                "'session_token': 'MARK_SINGLE'", "\"app_client_secret\":\"MARK_NESTED\"");
        String control = "user_password_hint=shown session_token_count=2 client_secretary=visible";
        var events = new ArrayList<AntEvent>();
        var output = new java.io.ByteArrayOutputStream();
        var original = System.out;
        try (var console = new java.io.PrintStream(output);
             var report = new ant.report.AntReport(dir.toString());
             var scope = AntCore.start("compound", config)) {
            System.setOut(console);
            AntCore.events().subscribe(events::add);
            for (String field : fields) {
                var run = report.begin("case-" + events.size(), "suite", "compound", "local", field, 1);
                try (var subscription = AntCore.events().subscribe(run::accept)) {
                    AntLogger.info(field);
                    AntCore.run(AntEvent.Kind.ACTION, "inspect", field, () -> {});
                    AntCore.run(AntEvent.Kind.ACTION, "inspect", control, () -> {});
                    new AntLogger(field, "INFO").log(events.getLast());
                }
            }
        } finally {
            System.setOut(original);
        }
        String html = java.nio.file.Files.readString(dir.resolve("index.html"));
        assertEquals(fields.size(), events.stream().filter(e -> e.target().contains("[REDACTED]")).count());
        for (String sink : java.util.List.of(events.toString(), output.toString(), html)) {
            assertFalse(sink.contains("MARK_"));
            assertTrue(sink.contains(control));
        }
    }

    @Test
    void closedScopeReleasesSubscriptionsAndListenerCannotReplaceActionError() {
        var events = new ArrayList<AntEvent>();
        ant.event.AntEventBus bus;
        try (var scope = AntCore.start("case", config)) {
            bus = AntCore.events();
            bus.subscribe(event -> { throw new AssertionError("listener"); });
            bus.subscribe(events::add);
            var failure = new IllegalStateException();
            assertSame(failure, assertThrows(IllegalStateException.class, () ->
                    AntCore.run(AntEvent.Kind.ACTION, "click", "button", () -> { throw failure; })));
            scope.failed(failure, false);
        }
        bus.publish(events.getFirst());
        assertEquals(2, events.size());
    }

    @Test
    void validatesSettings() {
        assertThrows(IllegalArgumentException.class, () -> config.getDuration("test.timeout", 0));
        assertThrows(IllegalArgumentException.class, () -> config.getString("test.missing"));
        assertNull(assertThrows(IllegalArgumentException.class, () -> new AntLogger("test", "BAD")).getCause());
        String key = "test.invalidNumber";
        var prior = System.setProperty(key, "MARK_INVALID");
        try {
            var error = assertThrows(IllegalArgumentException.class, () -> config.getInt(key, 1));
            assertTrue(error.getMessage().contains(key));
            assertNull(error.getCause());
        } finally {
            if (prior == null) System.clearProperty(key);
            else System.setProperty(key, prior);
        }
        assertEquals(500, config.getInt("test.delay", 500));
    }
}
