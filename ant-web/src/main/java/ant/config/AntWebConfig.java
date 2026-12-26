package ant.config;

import java.net.URI;
import java.time.Duration;

public record AntWebConfig(String baseUrl, boolean headless, Duration actionTimeout, Duration assertionTimeout,
                           Duration navigationTimeout, boolean captureOnFailure, boolean captureOnSuccess) {

    public AntWebConfig(String baseUrl, boolean headless, Duration actionTimeout, Duration assertionTimeout,
                        Duration navigationTimeout, boolean captureOnFailure) {
        this(baseUrl, headless, actionTimeout, assertionTimeout, navigationTimeout, captureOnFailure, false);
    }

    public static AntWebConfig load(String defaultBaseUrl) {
        return load(AntWebConfig.class, defaultBaseUrl);
    }

    public static AntWebConfig load(Class<?> testClass, String defaultBaseUrl) {
        return from(AntConfig.load(testClass), defaultBaseUrl);
    }

    public static AntWebConfig from(AntConfig file, String defaultBaseUrl) {
        String baseUrl = file.getString("ant.baseUrl", defaultBaseUrl);
        if (!baseUrl.isBlank()) {
            URI uri;
            try {
                uri = URI.create(baseUrl);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Invalid ant.baseUrl");
            }
            if (uri.getHost() == null || uri.getPort() > 65535 || !("http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme()))) {
                throw new IllegalArgumentException("ant.baseUrl must be an absolute HTTP or HTTPS URL.");
            }
        }
        return new AntWebConfig(baseUrl, file.getBoolean("ant.headless", true),
                file.getDuration("ant.actionTimeoutMs", 5_000),
                file.getDuration("ant.assertionTimeoutMs", 5_000),
                file.getDuration("ant.navigationTimeoutMs", 15_000),
                file.getBoolean("ant.captureOnFailure", true),
                file.getBoolean("ant.captureOnSuccess", false));
    }
}
