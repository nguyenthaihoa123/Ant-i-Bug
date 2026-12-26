package ant.api;

import ant.config.AntConfig;
import ant.core.AntCore;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;

public final class AntAPI {
    static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private AntAPI() {}

    public static Client at(String baseUrl) {
        return new Client(baseUrl, Duration.ofSeconds(15), null);
    }

    public static Client configured() {
        AntConfig settings = AntCore.config();
        return at(AntCore.environment().apiBaseUrl())
                .timeout(settings.getDuration("ant.api.timeoutMs", 15_000));
    }

    public static Client service(String name) { return AntApiFixtures.current().client(name); }

    public static AntRequest get(String path) { return configured().get(path); }
    public static AntRequest post(String path) { return configured().post(path); }
    public static AntRequest put(String path) { return configured().put(path); }
    public static AntRequest patch(String path) { return configured().patch(path); }
    public static AntRequest delete(String path) { return configured().delete(path); }

    /** Immutable defaults, with credentials scoped to this base URL only. */
    public static final class Client {
        private final String base;
        private final Duration timeout;
        private final java.util.function.Supplier<AntAuth> auth;

        private Client(String base, Duration timeout, java.util.function.Supplier<AntAuth> auth) {
            URI uri = URI.create(base);
            if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                throw new IllegalArgumentException("Expected an absolute HTTP(S) API base URL without credentials, query or fragment");
            }
            this.base = base.endsWith("/") ? base : base + "/";
            this.timeout = timeout;
            this.auth = auth;
        }

        public Client auth(AntAuth auth) { Objects.requireNonNull(auth); return new Client(base, timeout, () -> auth); }
        public Client auth(AntTokenManager manager) { return new Client(base, timeout, manager::current); }
        public Client timeout(Duration timeout) { return new Client(base, Objects.requireNonNull(timeout), auth); }

        public AntRequest request(String method, String path) {
            URI relative = URI.create(path);
            if (relative.isAbsolute() || path.startsWith("//") || relative.getFragment() != null) {
                throw new IllegalArgumentException("Use a relative API path");
            }
            var request = new AntRequest(method, base + (path.startsWith("/") ? path.substring(1) : path), timeout);
            return auth == null ? request : request.credentials(auth);
        }
        public AntRequest get(String path) { return request("GET", path); }
        public AntRequest post(String path) { return request("POST", path); }
        public AntRequest put(String path) { return request("PUT", path); }
        public AntRequest patch(String path) { return request("PATCH", path); }
        public AntRequest delete(String path) { return request("DELETE", path); }
    }
}
