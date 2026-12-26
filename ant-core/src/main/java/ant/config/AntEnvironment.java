package ant.config;

import ant.core.AntCore;
import java.util.HashMap;
import java.util.Map;

/** Test-local overrides for endpoints assigned at runtime, e.g. ephemeral HTTP ports. */
public final class AntEnvironment {
    private final AntConfig config;
    private final Map<String, String> overrides = new HashMap<>();

    public AntEnvironment(AntConfig config) { this.config = config; }
    public static AntEnvironment current() { return AntCore.environment(); }
    public String name() { return config.environment(); }
    public String get(String key) {
        return overrides.containsKey(key) ? overrides.get(key) : config.getString(key);
    }
    public String get(String key, String fallback) {
        return overrides.getOrDefault(key, config.getString(key, fallback));
    }
    public void set(String key, String value) {
        if (key.isBlank() || key.equals("ant.environment")) throw new IllegalArgumentException("Invalid override key");
        overrides.put(key, java.util.Objects.requireNonNull(value));
    }
    public String service(String name) { return get("ant.service." + name + ".baseUrl"); }
    public String database(String name) { return get("ant.db." + name + ".url"); }
    public String apiBaseUrl() { return get("ant.api.baseUrl", get("ant.baseUrl", "")); }
}
