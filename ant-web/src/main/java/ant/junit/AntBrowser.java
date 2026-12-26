package ant.junit;

import ant.config.AntConfig;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

enum AntBrowser {
    CHROMIUM, FIREFOX, WEBKIT;

    static AntBrowser configured(AntConfig settings) {
        return parse(settings.getString("ant.browser", "chromium"), "ant.browser");
    }

    static List<AntBrowser> matrix(AntConfig settings) {
        String browsers = settings.getString("ant.browsers", "");
        if (browsers.isBlank()) return List.of(configured(settings));
        return Arrays.stream(browsers.split(",", -1)).map(name -> parse(name, "ant.browsers")).distinct().toList();
    }

    private static AntBrowser parse(String name, String key) {
        try {
            return valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Expected chromium, firefox or webkit for " + key);
        }
    }

    BrowserType engine(Playwright playwright) {
        return switch (this) {
            case CHROMIUM -> playwright.chromium();
            case FIREFOX -> playwright.firefox();
            case WEBKIT -> playwright.webkit();
        };
    }
}
