package ant.config;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Properties;

public final class AntConfig {
    private final Properties values = new Properties();
    private final String environment;

    private AntConfig(Class<?> anchor) {
        read(anchor, "/ant-web.properties", false);
        read(anchor, "/ant.properties", false);
        environment = getString("ant.environment", "");
        if (!environment.isEmpty()) {
            if (!environment.matches("[A-Za-z0-9_-]+")) {
                throw new IllegalArgumentException("Invalid ant.environment");
            }
            read(anchor, "/environments/" + environment + ".properties", true);
            values.setProperty("ant.environment", environment);
        }
    }

    public static AntConfig load(Class<?> anchor) {
        return new AntConfig(anchor);
    }

    private void read(Class<?> anchor, String path, boolean required) {
        try (var input = anchor.getResourceAsStream(path)) {
            if (input != null) {
                values.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            } else if (required) {
                throw new IllegalArgumentException("Missing configuration for ant.environment");
            }
        } catch (IOException error) {
            throw new IllegalArgumentException("Cannot read " + path, error);
        }
    }

    public String environment() {
        return environment;
    }

    public String getString(String key) {
        String value = getString(key, null);
        if (value == null) throw new IllegalArgumentException("Missing property " + key);
        return value;
    }

    public String getString(String key, String fallback) {
        String value = System.getProperty(key);
        if (value == null) {
            String variable = key.replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                    .replace('.', '_').replace('-', '_').toUpperCase(Locale.ROOT);
            value = System.getenv(variable);
        }
        if (value == null) value = values.getProperty(key, fallback);
        return value == null ? null : value.strip();
    }

    public boolean getBoolean(String key, boolean fallback) {
        return switch (getString(key, Boolean.toString(fallback)).toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(key + " must be true or false.");
        };
    }

    public int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(getString(key, Integer.toString(fallback)));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be an integer.");
        }
    }

    public Duration getDuration(String key, int fallbackMillis) {
        int millis = getInt(key, fallbackMillis);
        if (millis <= 0) throw new IllegalArgumentException(key + " must be positive (ms).");
        return Duration.ofMillis(millis);
    }
}
