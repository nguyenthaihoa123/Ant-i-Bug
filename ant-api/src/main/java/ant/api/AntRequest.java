package ant.api;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.fasterxml.jackson.core.JsonProcessingException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

public final class AntRequest {
    private final String method;
    private final String url;
    private final Map<String,String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final List<String> query = new ArrayList<>();
    private Duration timeout;
    private java.util.function.Supplier<AntAuth> credentials;
    private HttpRequest.BodyPublisher body = HttpRequest.BodyPublishers.noBody();

    AntRequest(String method, String url, Duration timeout) {
        this.method = method.toUpperCase(Locale.ROOT);
        this.url = url;
        timeout(timeout);
    }

    public AntRequest timeout(Duration duration) {
        if (duration.isNegative() || duration.isZero()) throw new IllegalArgumentException("Invalid HTTP timeout");
        timeout = duration;
        return this;
    }

    public AntRequest header(String name, String value) {
        headers.put(name, Objects.requireNonNull(value));
        return this;
    }

    public AntRequest headers(Map<String,String> values) { values.forEach(this::header); return this; }
    public AntRequest auth(AntAuth auth) { Objects.requireNonNull(auth); return credentials(() -> auth); }
    AntRequest credentials(java.util.function.Supplier<AntAuth> provider) { credentials = provider; return this; }
    public AntRequest bodyTemplate(String resource) { return body(ant.data.AntDataMapping.resource(resource)); }
    public URI uri() { return URI.create(url); }

    static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }

    public AntRequest query(String key, Object value) {
        query.add((encode(key) + "=" + encode(Objects.requireNonNull(value).toString())).replace("+", "%20"));
        return this;
    }

    public AntRequest body(Object value) {
        try {
            return raw(value instanceof String text ? text : AntAPI.JSON.writeValueAsString(value), "application/json");
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Cannot serialize JSON body", failure);
        }
    }

    public AntRequest raw(String text, String mediaType) {
        body = HttpRequest.BodyPublishers.ofString(text, StandardCharsets.UTF_8);
        return header("Content-Type", mediaType);
    }

    public AntRequest form(Map<String,String> values) {
        StringJoiner fields = new StringJoiner("&");
        values.forEach((key, value) -> fields.add(encode(key) + "=" + encode(value)));
        return raw(fields.toString(), "application/x-www-form-urlencoded");
    }

    public AntResponse send() {
        if (credentials != null) credentials.get().apply(this);
        String suffix = query.isEmpty() ? "" : (url.contains("?") ? "&" : "?") + String.join("&", query);
        var builder = HttpRequest.newBuilder(URI.create(url + suffix)).timeout(timeout).method(method, body);
        headers.forEach(builder::header);
        var request = builder.build();
        return AntCore.measure(Kind.API, method, "HTTP", () -> {
            long start = System.nanoTime();
            try {
                var response = AntAPI.HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
                return new AntResponse(response, Duration.ofNanos(System.nanoTime() - start));
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("HTTP request interrupted", failure);
            } catch (IOException failure) {
                throw new UncheckedIOException("HTTP transport failure", failure);
            }
        });
    }
}
