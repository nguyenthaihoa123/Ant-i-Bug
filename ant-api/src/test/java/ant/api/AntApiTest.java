package ant.api;

import ant.config.AntConfig;
import ant.core.AntCore;
import ant.data.AntDataContext;
import ant.event.AntEvent;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.opentest4j.AssertionFailedError;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class AntApiTest {
    private HttpServer server;
    private AntAPI.Client api;
    private final AtomicReference<String> seen = new AtomicReference<>();

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                String apiKey = exchange.getRequestHeaders().getFirst("X-Key");
                String data = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                seen.set(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + auth + " " + apiKey + " " + data);
                byte[] body = "{\"access_token\":\"test-token\",\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(exchange.getRequestURI().getPath().endsWith("/missing") ? 404 : 200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        api = AntAPI.at("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
    }

    @AfterEach void stop() { server.stop(0); }

    @Test void requestsAndAuth() {
        var token = AntAuth.clientCredentials(api, "/token", "client", "secret", "orders read");
        assertEquals("POST /api/token Basic Y2xpZW50OnNlY3JldA== null grant_type=client_credentials&scope=orders+read", seen.get());
        api.auth(token).post("items").query("q", "a&b c").body(Map.of("id", 1)).send().verifyStatus(200);
        assertEquals("POST /api/items?q=a%26b%20c Bearer test-token null {\"id\":1}", seen.get());
        var response = api.get("/missing").auth(AntAuth.apiKey("X-Key", "demo")).send().verifyStatus(404);
        assertFalse(response.isSuccessful());
        response.verifyJsonPresent("$.ok").verifyJson("$.ok", true);
        assertThrows(AssertionFailedError.class, () -> response.verifyJsonPresent("$.missing"));
        assertEquals("application/json", response.header("Content-Type"));
        assertTrue(seen.get().contains("null demo"));
        assertThrows(AssertionFailedError.class, () -> response.verifyStatus(200));
        assertThrows(AssertionFailedError.class, () -> response.verifyJson("$.missing", 1));
        assertThrows(IllegalArgumentException.class, () -> api.get("//other/path"));
        assertThrows(IllegalArgumentException.class, () -> api.get("https://other.test"));
        for (var request : List.of(api.put("p"), api.patch("p"), api.delete("p"))) {
            assertTrue(request.send().isSuccessful());
            assertTrue(seen.get().contains("null null"));
        }
    }

    @Test void separatesMissingPathsFromMalformedQueriesAndHttpTimeouts() {
        try (var scope = AntCore.start("response", AntConfig.load(getClass()))) {
            var response = api.get("/missing").send().verifyStatus(404).verifyJsonAbsent("$.absent");
            assertThrows(AssertionFailedError.class, () -> response.verifyJson("$.absent", null));
            assertTrue(AntCore.softFailures().isEmpty());
            response.softVerifyStatus(200).softVerifyJson("$.ok", false)
                    .softVerifyJsonPresent("$.absent").softVerifyJsonAbsent("$.ok").softVerifyStatus(404);
            assertThrows(com.jayway.jsonpath.InvalidPathException.class, () -> response.softVerifyJsonPresent("$["));
            assertEquals(4, AntCore.softFailures().size());
        }
        var release = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/api/slow", exchange -> {
            try (exchange) {
                release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            var timeout = assertThrows(java.io.UncheckedIOException.class,
                    () -> api.get("/slow").timeout(java.time.Duration.ofMillis(200)).send());
            assertInstanceOf(java.net.http.HttpTimeoutException.class, timeout.getCause());
        } finally {
            release.countDown();
        }
    }

    @Test void jsonAndSchema() {
        var data = AntJsonPath.parse("{\"items\":[{\"id\":1},{\"id\":2}],\"nullable\":null}");
        assertEquals(1, data.getInt("$.items[0].id"));
        assertEquals(List.of(1, 2), data.getList("$.items[*].id", Integer.class));
        assertTrue(data.exists("$.nullable"));
        assertFalse(data.exists("$.missing"));
        assertFalse(data.exists("$.items[?(@.id > 5)]"));
        var schema = AntSchema.parse("{\"type\":\"object\",\"required\":[\"name\"]}");
        schema.verify("{\"name\":\"Ant\"}");
        assertThrows(AssertionFailedError.class, () -> schema.verify("{}"));
        assertThrows(IllegalArgumentException.class, () -> AntSchema.parse("{\"$ref\":\"https://example.test/schema\"}"));
    }

    @Test void contextsAndLogsAreIsolated() {
        var config = AntConfig.load(getClass());
        List<AntEvent> events = new ArrayList<>();
        try (var outer = AntCore.start("api", config)) {
            AntCore.events().subscribe(events::add);
            api.get("/token").auth(AntAuth.bearer("secret")).send().save("$.access_token", "token");
            assertEquals("test-token", AntDataContext.get("token"));
            try (var inner = AntCore.start("other", config)) {
                assertFalse(AntDataContext.contains("token"));
                AntDataContext.put("id", 99);
                assertEquals(99, AntDataContext.get("id", Integer.class));
            }
            CompletableFuture.runAsync(() -> assertThrows(IllegalStateException.class, () -> AntDataContext.get("token"))).join();
            assertFalse(AntDataContext.contains("id"));
            assertTrue(events.stream().anyMatch(e -> e.kind() == AntEvent.Kind.API));
            assertFalse(events.toString().contains("secret"));
            assertFalse(events.toString().contains("test-token"));
        }
        assertThrows(IllegalStateException.class, () -> AntDataContext.get("token"));
    }
}
