package ant.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;

final class Appium implements AutoCloseable {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();
    private final String base;
    private String session = "";
    private boolean android;
    private final Thread owner = Thread.currentThread();

    Appium(URI server) {
        base = server.toString().replaceFirst("/+$", "") + "/session";
    }

    void start(AntMobile.Device device) {
        android = device.platform() == AntMobile.Platform.Android;
        var caps = Map.of("platformName", device.platform().name(),
                "appium:automationName", android ? "UiAutomator2" : "XCUITest",
                "appium:udid", device.udid(), "appium:app", device.app());
        var value = send("POST", "", Map.of("capabilities", Map.of("alwaysMatch", caps)), 120_000_000_000L);
        String id = value.path("sessionId").asText("");
        if (!id.matches("[a-zA-Z0-9_-]+")) throw new IllegalStateException("Invalid Appium session");
        session = "/" + id;
        command("timeouts", Map.of("implicit", 0));
    }

    boolean editable(String path, long deadline) {
        String attribute = android ? "class" : "type";
        var type = probe(path + "/attribute/" + attribute, null, deadline).asText();
        return android ? type.endsWith("EditText")
                : type.matches("XCUIElementType(TextField|SecureTextField|TextView|SearchField)");
    }

    JsonNode command(String path, Object body) {
        return send(body == null ? "GET" : "POST", "/" + path, body, 30_000_000_000L);
    }

    JsonNode probe(String path, Object body, long deadline) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw timeout();
        return send(body == null ? "GET" : "POST", "/" + path, body, remaining);
    }

    static IllegalStateException timeout() { return new IllegalStateException("Native locator timeout"); }

    private JsonNode send(String method, String path, Object body, long nanos) {
        if (Thread.currentThread() != owner || (session.isEmpty() && !path.isEmpty())) {
            throw new IllegalStateException("Inactive mobile invocation");
        }
        try {
            var request = HttpRequest.newBuilder(URI.create(base + session + path))
                    .timeout(Duration.ofNanos(nanos)).header("Content-Type", "application/json")
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            var value = JSON.readTree(response.body()).path("value");
            if (response.statusCode() == 404 && !method.equals("DELETE")
                    && ("stale element reference".equals(value.path("error").asText())
                    || "no such element".equals(value.path("error").asText()))) throw new Stale();
            if (response.statusCode() / 100 != 2 || value.isMissingNode() || value.has("error")) {
                throw new IllegalStateException("Appium rejected request (" + response.statusCode() + ")");
            }
            return value;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Mobile invocation interrupted");
        } catch (HttpTimeoutException expired) {
            throw new IllegalStateException("Appium request timeout");
        } catch (IOException invalid) {
            throw new IllegalStateException("Appium transport or response error");
        }
    }

    static final class Stale extends IllegalStateException {}

    @Override public void close() {
        boolean interrupted = Thread.interrupted();
        try {
            if (!session.isEmpty()) send("DELETE", "", null, 15_000_000_000L);
        } finally {
            session = "";
            client.close();
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
