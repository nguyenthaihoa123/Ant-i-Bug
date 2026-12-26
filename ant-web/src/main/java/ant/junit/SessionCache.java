package ant.junit;

import ant.config.AntConfig;
import ant.config.AntWebConfig;
import ant.web.AntWebContext;
import ant.web.AntWebFixture;
import ant.web.AntWebSession;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.List;
import java.util.function.Consumer;

/** Only immutable storage state crosses threads. No Playwright objects are retained. */
final class SessionCache {
    private record Key(ClassLoader loader, String env, String url, String browser, String profile) {}
    private static final ExtensionContext.Namespace NS = ExtensionContext.Namespace.create(SessionCache.class);
    private String state;
    private long created;

    record Profile(String name, long ttl) {}

    static Profile profile(ExtensionContext context, AntConfig settings) {
        var annotation = context.getRequiredTestMethod().getAnnotation(AntSession.class);
        if (annotation == null) annotation = context.getRequiredTestClass().getAnnotation(AntSession.class);
        if (annotation == null) return null;
        String profile = annotation.value().strip();
        if (profile.isEmpty()) throw new ExtensionConfigurationException("Empty @AntSession profile");
        return new Profile(profile, settings.getDuration("ant.session.ttlMs", 900_000).toNanos());
    }

    static String resolve(ExtensionContext context, AntConfig settings, AntWebConfig config,
                          Browser browser, List<AntWebFixture> fixtures, Profile profile) {
        if (profile == null) return null;
        var key = new Key(context.getRequiredTestClass().getClassLoader(), settings.environment(), config.baseUrl(),
                browser.browserType().name(), profile.name());
        var cache = context.getRoot().getStore(NS).getOrComputeIfAbsent(key, k -> new SessionCache(), SessionCache.class);
        return cache.load(context, profile.name(), profile.ttl(), config, browser, fixtures);
    }

    private synchronized String load(ExtensionContext context, String profile, long ttl, AntWebConfig config,
                                     Browser browser, List<AntWebFixture> fixtures) {
        if (state != null && System.nanoTime() - created < ttl) {
            var validators = fixtures.stream().map(f -> f.sessionValidators().get(profile))
                    .filter(java.util.Objects::nonNull).toList();
            if (validators.size() > 1) throw new ExtensionConfigurationException("Duplicate validator for " + profile);
            if (validators.isEmpty()) return state;
            try (var restored = new AntWebSession(browser, config, state, false, false)) {
                AntWebExtension.installFixtures(fixtures, restored.web());
                if (validators.getFirst().valid(restored.web().context())) return state;
            }
            state = null;
        }
        var logins = fixtures.stream().map(f -> f.sessions().get(profile)).filter(java.util.Objects::nonNull).toList();
        if (logins.size() != 1) throw new ExtensionConfigurationException("Expected exactly one session provider for " + profile);
        Consumer<AntWebContext> login = logins.getFirst();
        String snapshot;
        try (var setup = new AntWebSession(browser, config, null, false, false);
             var capture = ant.core.AntCore.config().getBoolean("ant.captureOnStep", false)
                     ? AntWebExtension.subscribeCapture(context, setup) : null) {
            AntWebExtension.installFixtures(fixtures, setup.web());
            var web = setup.web().context();
            login.accept(web);
            snapshot = web.playwrightContext().storageState(new BrowserContext.StorageStateOptions().setIndexedDB(true));
        }
        // Publish only after the setup context closed successfully.
        state = snapshot;
        created = System.nanoTime();
        return state;
    }
}
