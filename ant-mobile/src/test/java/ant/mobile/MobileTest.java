package ant.mobile;

import ant.config.AntConfig;
import ant.core.AntCore;
import ant.data.*;
import ant.assertions.AntAssert;
import ant.mobile.AntMobile.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import java.io.IOException;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class MobileTest {
    final ObjectMapper json = new ObjectMapper();
    final AntConfig config = AntConfig.load(getClass());
    final Capture off = new Capture(false, false, false);
    final List<String> calls = new CopyOnWriteArrayList<>();
    final Set<String> active = ConcurrentHashMap.newKeySet();
    final AtomicInteger ids = new AtomicInteger();
    HttpServer server;
    URI url;
    volatile boolean setupError, clickError, dropActionResponse;
    volatile String input;
    volatile String oldChild, newChild;
    final AtomicInteger deletes = new AtomicInteger();

    @BeforeEach void setup() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/session", this::respond);
        server.start();
        url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }
    @AfterEach void stop() {
        server.stop(0);
        assertTrue(active.isEmpty());
    }

    void respond(HttpExchange exchange) throws IOException {
        try (exchange) {
            var body = json.readTree(exchange.getRequestBody().readAllBytes());
            String path = exchange.getRequestURI().getPath();
            calls.add(path);
            int code = 200;
            Object value = null;
            if (path.equals("/session")) {
                var caps = body.path("capabilities").path("alwaysMatch");
                String platform = caps.path("platformName").asText();
                String driver = platform.equals("Android") ? "UiAutomator2" : "XCUITest";
                if (!driver.equals(caps.path("appium:automationName").asText())) code = 400;
                else {
                    String id = platform + ids.incrementAndGet();
                    active.add(id);
                    value = Map.of("sessionId", id, "capabilities", caps);
                }
            } else if (exchange.getRequestMethod().equals("DELETE")) {
                deletes.incrementAndGet();
                if (!active.remove(path.split("/")[2])) code = 404;
            } else if (!active.contains(path.split("/")[2])) code = 404;
            else if (path.endsWith("/timeouts")) {
                if (setupError || body.path("implicit").asInt(-1) != 0) code = 500;
            } else if (path.endsWith("/elements")) {
                String query = body.path("value").asText();
                String id = query.equals("panel") ? "panel" : query.contains("old") ? "disabled"
                        : query.contains("save") ? "save" : query.contains("Text") ? "input"
                        : query.equals("result") ? "result" + ids.incrementAndGet() : "backup";
                if (query.equals("first") || query.equals("second")) id = query;
                if (query.equals("child")) id = path.endsWith("/first/elements") ? oldChild : newChild;
                value = query.equals("absent") || id == null ? List.of()
                        : List.of(Map.of("element-6066-11e4-a52e-4f735466cecf", id));
            } else if (path.endsWith("/enabled")) value = !path.contains("disabled");
            else if (path.endsWith("/displayed")) value = true;
            else if (path.endsWith("/attribute/class")) value = "android.widget.EditText";
            else if (path.endsWith("/attribute/type")) value = "XCUIElementTypeTextField";
            else if (path.endsWith("/text")) value = "Saved";
            else if (path.endsWith("/value")) {
                input = body.path("text").asText();
                if (dropActionResponse) return;
            } else if (path.endsWith("/click")) {
                if (dropActionResponse) return;
                if (clickError) code = 500;
            } else if (path.endsWith("/screenshot")) value = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
            else code = 400;
            if (code != 200) value = Map.of("error", "unknown error", "message", "PRIVATE_SENTINEL");
            byte[] bytes = json.writeValueAsBytes(Collections.singletonMap("value", value));
            exchange.sendResponseHeaders(code, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    Device device(Platform platform) { return new Device(url, platform, "test", "fixture", 3000); }
    long count(String suffix) { return calls.stream().filter(p -> p.endsWith(suffix)).count(); }

    @Test @ExtendWith(AntDataExtension.class) @AntData("native.json")
    void nativeFlow() throws Throwable {
        String name = AntMapData.mapData("#name");
        for (var platform : Platform.values()) {
            var events = new ArrayList<String>();
            Path dir = AntMobile.run(config, device(platform), new Capture(true, false, false), mobile -> {
                AntCore.events().subscribe(e -> events.add(e.toString()));
                var home = mobile.page(NativeSmoke.Home.class);
                mobile.step("save", () -> home.submit(name));
                AntAssert.verifyEquals("Saved", home.form.result.text());
                AntAssert.verifyEquals("Saved", home.form.result.text());
            });
            assertEquals(name, input);
            assertFalse(events.toString().contains(name));
            assertFalse(Files.readString(dir.resolve("index.html")).contains(name));
            assertTrue(Files.size(dir.resolve("step-1.png")) > 0);
            assertFalse(Files.exists(dir.resolve("screenshot.png")));
        }
        assertEquals(2, count("/save/click"));
        assertEquals(2, count("/input/value"));
        assertEquals(4, calls.stream().filter(p -> p.endsWith("/text")).distinct().count());
        assertEquals(0, count("/backup/click"));
        assertTrue(count("/panel/elements") > 0);
    }

    @Test void teardownAndFreshAttempt() throws Throwable {
        setupError = true;
        assertThrows(IllegalStateException.class, () -> AntMobile.run(config, device(Platform.Android), off, m -> fail()));
        assertTrue(active.isEmpty());
        setupError = false;
        clickError = true;
        var error = assertThrows(IllegalStateException.class, () ->
                AntMobile.run(config, device(Platform.iOS), new Capture(false, false, true),
                        m -> m.page(NativeSmoke.Home.class).form.save.tap()));
        assertFalse(error.toString().contains("PRIVATE_SENTINEL"));
        assertEquals(1, count("/click"));
        assertEquals(1, count("/screenshot"));
        assertTrue(active.isEmpty());
        clickError = false;
        Path dir = AntMobile.run(config, device(Platform.iOS), new Capture(false, true, false),
                m -> m.step("retry", m.page(NativeSmoke.Home.class).form.save::tap));
        assertTrue(Files.exists(dir.resolve("screenshot.png")));
        assertEquals(2, count("/screenshot"));
        assertEquals(3, count("/session"));
    }

    @Test void droppedActionResponseDoesNotResendTapOrType() throws Throwable {
        dropActionResponse = true;
        for (var platform : Platform.values()) {
            calls.clear();
            AntMobile.run(config, device(platform), off, mobile -> {
                var form = mobile.page(NativeSmoke.Home.class).form;
                var tap = assertThrows(IllegalStateException.class, form.save::tap);
                assertEquals("Appium transport or response error", tap.getMessage());
                var type = assertThrows(IllegalStateException.class, () -> form.name.type("fixture"));
                assertEquals("Appium transport or response error", type.getMessage());
            });
            assertEquals(1, count("/click"));
            assertEquals(1, count("/save/click"));
            assertEquals(1, count("/value"));
            assertEquals(1, count("/input/value"));
            assertEquals("fixture", input);
            assertTrue(active.isEmpty());
        }
    }

    static class Panels {
        @Native(android={"id=first", "id=second"}, ios={"accessibility id=first", "accessibility id=second"})
        Panel panel;
    }

    static class Panel {
        @Native(android="id=child", ios="accessibility id=child") NativeElement save;
        @Native(android="id=child", ios="accessibility id=child") List<NativeElement> rows;
    }

    @Test void componentFallbackUsesFirstActionableChild() throws Throwable {
        for (var platform : Platform.values()) {
            for (String first : new String[]{null, "disabled", "oldSave"}) {
                calls.clear();
                oldChild = first;
                newChild = "newSave";
                int closed = deletes.get();
                AntMobile.run(config, device(platform), off, mobile -> {
                    var panel = mobile.page(Panels.class).panel;
                    assertEquals(1, panel.rows.size());
                    panel.save.tap();
                });
                boolean both = "oldSave".equals(first);
                assertEquals(1, count("/click"));
                assertEquals(1, count(both ? "/oldSave/click" : "/newSave/click"));
                if (both) assertEquals(0, count("/second/displayed"));
                assertEquals(closed + 1, deletes.get());
                assertTrue(active.isEmpty());
            }
        }
    }

    @Test void componentTimeoutHasOneBudgetAndNoDispatch() throws Throwable {
        oldChild = "disabled";
        newChild = null;
        for (var platform : Platform.values()) {
            calls.clear();
            int closed = deletes.get();
            AntMobile.run(config, new Device(url, platform, "test", "fixture", 600), off, mobile -> {
                var save = mobile.page(Panels.class).panel.save;
                long start = System.nanoTime();
                assertThrows(IllegalStateException.class, save::tap);
                long elapsed = (System.nanoTime() - start) / 1_000_000;
                assertTrue(elapsed >= 500 && elapsed < 1100, "duration " + elapsed);
            });
            assertTrue(count("/first/elements") > 0 && count("/second/elements") > 0);
            assertEquals(0, count("/click"));
            assertEquals(closed + 1, deletes.get());
            assertTrue(active.isEmpty());
        }
    }

    static class Missing {
        @Native(android={"id=absent","id=absent","id=absent"}, ios="id=absent") NativeElement field;
        @Native(android={"id=absent","id=result"}, ios="id=result") List<NativeElement> rows;
    }

    @Test void listIsScopedAndReevaluated() throws Throwable {
        AntMobile.run(config, device(Platform.Android), off, mobile -> {
            var rows = mobile.page(Missing.class).rows;
            assertEquals(1, rows.size());
            assertThrows(IndexOutOfBoundsException.class, () -> rows.get(1));
            assertEquals("Saved", rows.getFirst().text());
        });
    }

    @Test void sharedTimeout() {
        var device = new Device(url, Platform.Android, "test", "fixture", 350);
        assertThrows(IllegalStateException.class, () -> AntMobile.run(config, device, off, m -> {
            var field = m.page(Missing.class).field;
            long start = System.nanoTime();
            try { field.tap(); } finally {
                long elapsed = (System.nanoTime() - start) / 1_000_000;
                assertTrue(elapsed >= 300 && elapsed < 900, "duration " + elapsed);
            }
        }));
        assertEquals(0, count("/click"));
        assertEquals(0, count("/screenshot"));
    }

    @Test void invalidConfig() {
        assertThrows(IllegalArgumentException.class, () -> new Device(url, Platform.Android, "", "app", 100));
        assertThrows(IllegalArgumentException.class, () -> new Device(url, Platform.iOS, "id", "app", 0));
        assertTrue(calls.isEmpty());
    }

    @Test void concurrentSessions() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = new ArrayList<Future<Path>>();
            for (var platform : Platform.values()) results.add(pool.submit(() -> {
                try {
                    return AntMobile.run(config, device(platform), off, m -> {
                        AntCore.data().put("owner", platform);
                        barrier.await(5, TimeUnit.SECONDS);
                        assertEquals(platform, AntCore.data().get("owner"));
                        m.page(NativeSmoke.Home.class).form.save.tap();
                    });
                } catch (Throwable e) { throw new AssertionError(e); }
            }));
            assertNotEquals(results.getFirst().get(), results.getLast().get());
        }
        assertEquals(2, count("/save/click"));
        assertEquals(0, count("/screenshot"));
    }
}
