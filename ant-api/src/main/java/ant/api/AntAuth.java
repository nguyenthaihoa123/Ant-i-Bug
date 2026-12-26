package ant.api;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Objects;

public final class AntAuth {
    private final String header;
    private final String value;

    private AntAuth(String header, String value) {
        if (header.isBlank() || value.isBlank()) throw new IllegalArgumentException("Missing API credentials");
        this.header = header;
        this.value = value;
    }

    public static AntAuth bearer(String token) {
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Empty bearer token");
        return new AntAuth("Authorization", "Bearer " + token);
    }

    public static AntAuth basic(String username, String password) {
        if (username.contains(":")) throw new IllegalArgumentException("Invalid basic username");
        String credentials = username + ":" + Objects.requireNonNull(password);
        return new AntAuth("Authorization", "Basic " + Base64.getEncoder()
                .encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
    }

    public static AntAuth apiKey(String header, String key) { return new AntAuth(header, key); }

    public static AntAuth clientCredentials(AntAPI.Client server, String tokenPath,
                                            String clientId, String secret, String scope) {
        return bearer(exchange(server, tokenPath, clientId, secret, scope).json().getString("$.access_token"));
    }

    static AntResponse exchange(AntAPI.Client server, String tokenPath, String clientId, String secret, String scope) {
        var form = new LinkedHashMap<String, String>();
        form.put("grant_type", "client_credentials");
        if (scope != null && !scope.isBlank()) form.put("scope", scope);
        return server.post(tokenPath).auth(basic(AntRequest.encode(clientId), AntRequest.encode(secret)))
                .form(form).send().verifyStatus(200);
    }

    void apply(AntRequest request) { request.header(header, value); }
    @Override public String toString() { return "AntAuth[redacted]"; }
}
