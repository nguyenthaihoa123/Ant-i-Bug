package ant.api;

import ant.core.AntCore;
import ant.data.AntDataContext;
import ant.event.AntEvent.Kind;
import com.jayway.jsonpath.PathNotFoundException;
import org.opentest4j.AssertionFailedError;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

public final class AntResponse {
    private final HttpResponse<byte[]> response;
    private final Duration elapsed;

    AntResponse(HttpResponse<byte[]> response, Duration elapsed) {
        this.response = response;
        this.elapsed = elapsed;
    }

    public java.net.URI uri() { return response.uri(); }
    public int statusCode() { return response.statusCode(); }
    public boolean isSuccessful() { return statusCode() >= 200 && statusCode() < 300; }
    public Duration elapsed() { return elapsed; }
    public HttpHeaders headers() { return response.headers(); }
    public String header(String name) { return headers().firstValue(name).orElse(null); }
    public byte[] bytes() { return response.body().clone(); }
    public String body() { return new String(response.body(), StandardCharsets.UTF_8); }
    public AntJsonPath json() { return AntJsonPath.parse(body()); }

    public <T> T as(Class<T> type) {
        try { return AntAPI.JSON.readValue(response.body(), type); }
        catch (IOException failure) { throw new IllegalArgumentException("Cannot map response to " + type.getName(), failure); }
    }

    public AntResponse save(String path, String key) {
        AntDataContext.put(key, json().get(path));
        return this;
    }

    public AntResponse verifyStatus(int expected) {
        AntCore.run(Kind.ASSERT, "verifyStatus", "HTTP " + statusCode(), () -> {
            if (expected != statusCode()) throw new AssertionFailedError("HTTP status", expected, statusCode());
        });
        return this;
    }

    public AntResponse verifyJson(String path, Object expected) {
        AntCore.run(Kind.ASSERT, "verifyJson", "JSON", () -> {
            Object actual;
            try { actual = json().get(path); }
            catch (PathNotFoundException missing) { throw new AssertionFailedError("Missing path " + path); }
            if (!Objects.deepEquals(expected, actual)) throw new AssertionFailedError("JSON mismatch at " + path, expected, actual);
        });
        return this;
    }

    public AntResponse verifyJsonPresent(String path) {
        AntCore.run(Kind.ASSERT, "verifyJsonPresent", "JSON", () -> {
            if (!json().exists(path)) throw new AssertionFailedError("Missing path " + path);
        });
        return this;
    }

    public AntResponse verifyJsonAbsent(String path) {
        AntCore.run(Kind.ASSERT, "verifyJsonAbsent", "JSON", () -> {
            if (json().exists(path)) throw new AssertionFailedError("Unexpected JSON path");
        });
        return this;
    }

    public AntResponse softVerifyStatus(int expected) {
        return collect(() -> verifyStatus(expected));
    }

    public AntResponse softVerifyJson(String path, Object expected) {
        return collect(() -> verifyJson(path, expected));
    }

    public AntResponse softVerifyJsonPresent(String path) {
        return collect(() -> verifyJsonPresent(path));
    }

    public AntResponse softVerifyJsonAbsent(String path) {
        return collect(() -> verifyJsonAbsent(path));
    }

    private AntResponse collect(Runnable check) {
        var failures = AntCore.softFailures();
        try {
            check.run();
        } catch (AssertionFailedError mismatch) {
            failures.add(mismatch);
        }
        return this;
    }

    public AntResponse verifySchema(AntSchema schema) {
        schema.verify(body());
        return this;
    }
}
