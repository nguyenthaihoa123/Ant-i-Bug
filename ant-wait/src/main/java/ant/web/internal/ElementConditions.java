package ant.web.internal;

import ant.wait.AntWaitEngine;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.opentest4j.AssertionFailedError;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

public final class ElementConditions {
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

    private ElementConditions() {
    }

    public static void state(Locator locator, double millis, WaitForSelectorState state) {
        locator.waitFor(new Locator.WaitForOptions().setState(state).setTimeout(millis));
    }

    public static void enabled(Locator locator, double millis) {
        assertThat(locator).isEnabled(new LocatorAssertions.IsEnabledOptions().setTimeout(millis));
    }

    public static void disabled(Locator locator, double millis) {
        assertThat(locator).isDisabled(new LocatorAssertions.IsDisabledOptions().setTimeout(millis));
    }

    public static void checked(Locator locator, double millis, boolean checked) {
        assertThat(locator).isChecked(new LocatorAssertions.IsCheckedOptions().setChecked(checked).setTimeout(millis));
    }

    public static void clickable(Locator locator, double millis) {
        var budget = new AntWaitEngine(millis);
        long remaining;
        while ((remaining = budget.remaining()) > 0) {
            try {
                if (PointerReadiness.accepts(locator, remaining, true) && budget.remaining() > 0) return;
            } catch (TimeoutError ignored) {
                // The locator or its layout may change before the deadline.
            }
            long pause = Math.min(30, budget.remaining());
            if (pause > 0) locator.page().waitForTimeout(pause);
        }
        throw new TimeoutError("Click readiness timed out");
    }

    public static void text(Locator locator, double millis, String expected) {
        assertThat(locator).hasText(expected, new LocatorAssertions.HasTextOptions().setTimeout(millis));
    }

    public static void text(Locator locator, double millis, Pattern expected) {
        assertThat(locator).hasText(expected, new LocatorAssertions.HasTextOptions().setTimeout(millis));
    }

    public static void textContains(Locator locator, double millis, String fragment) {
        assertThat(locator).containsText(fragment, new LocatorAssertions.ContainsTextOptions().setTimeout(millis));
    }

    public static void value(Locator locator, double millis, String expected) {
        assertThat(locator).hasValue(expected, new LocatorAssertions.HasValueOptions().setTimeout(millis));
    }

    public static void attribute(Locator locator, double millis, String name, String expected) {
        assertThat(locator).hasAttribute(name, expected, new LocatorAssertions.HasAttributeOptions().setTimeout(millis));
    }

    public static void count(Locator locator, double millis, int expected) {
        assertThat(locator).hasCount(expected, new LocatorAssertions.HasCountOptions().setTimeout(millis));
    }

    public static double timeoutMillis(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Wait timeout must be positive.");
        }
        double millis = timeout.toSeconds() * 1_000.0 + timeout.getNano() / 1_000_000.0;
        return Math.ceil(millis);
    }

    public static boolean isConditionFailure(AssertionFailedError failure) {
        // Playwright assertions put selector and browser errors on the second diagnostic line.
        String details = Objects.toString(failure.getMessage(), "").lines().skip(1).findFirst().orElse("");
        return !details.startsWith("Error: ") || details.equals("Error: element(s) not found");
    }
}
