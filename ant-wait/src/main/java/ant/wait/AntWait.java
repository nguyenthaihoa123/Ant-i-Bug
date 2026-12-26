package ant.wait;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;

import ant.web.AntWebElement;
import ant.web.ElementMatch;
import ant.web.ElementMatch.Operation;
import ant.web.internal.ElementConditions;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.opentest4j.AssertionFailedError;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

import static ant.web.internal.ElementConditions.DEFAULT_TIMEOUT;
import static ant.web.internal.ElementConditions.timeoutMillis;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

public final class AntWait {
    private AntWait() {
    }

    public static boolean until(java.util.function.BooleanSupplier condition) {
        return until(condition, DEFAULT_TIMEOUT);
    }

    public static boolean until(java.util.function.BooleanSupplier condition, Duration timeout) {
        return until(condition, timeout, Duration.ofMillis(100));
    }

    public static boolean until(java.util.function.BooleanSupplier condition, Duration timeout, Duration interval) {
        return AntCore.measure(Kind.WAIT, "until", "condition", () -> AntWaitEngine.until(condition, timeout, interval));
    }

    public static boolean toHaveFileDownloaded(java.nio.file.Path path, Duration timeout) {
        return until(() -> java.nio.file.Files.isRegularFile(path), timeout);
    }

    public static AntPageWait forPage(Page page) {
        return new AntPageWait(page, DEFAULT_TIMEOUT.toMillis());
    }

    public static boolean toBeVisible(AntWebElement element) {
        return toBeVisible(element, element.assertionTimeout());
    }

    public static boolean toBeVisible(AntWebElement element, Duration timeout) {
        return awaitState(element, WaitForSelectorState.VISIBLE, timeout);
    }

    public static boolean toBeInvisible(AntWebElement element) {
        return toBeInvisible(element, element.assertionTimeout());
    }

    public static boolean toBeInvisible(AntWebElement element, Duration timeout) {
        return awaitState(element, WaitForSelectorState.HIDDEN, timeout);
    }

    public static boolean toBeAttached(AntWebElement element) {
        return toBeAttached(element, element.assertionTimeout());
    }

    public static boolean toBeAttached(AntWebElement element, Duration timeout) {
        return awaitState(element, WaitForSelectorState.ATTACHED, timeout);
    }

    public static boolean toBeDetached(AntWebElement element) {
        return toBeDetached(element, element.assertionTimeout());
    }

    public static boolean toBeDetached(AntWebElement element, Duration timeout) {
        return awaitState(element, WaitForSelectorState.DETACHED, timeout);
    }

    public static boolean toBeEnabled(AntWebElement element) {
        return toBeEnabled(element, element.assertionTimeout());
    }

    public static boolean toBeEnabled(AntWebElement element, Duration timeout) {
        return await("toBeEnabled", element, timeout, ElementConditions::enabled);
    }

    public static boolean toBeDisabled(AntWebElement element) {
        return toBeDisabled(element, element.assertionTimeout());
    }

    public static boolean toBeDisabled(AntWebElement element, Duration timeout) {
        return await("toBeDisabled", element, timeout, ElementConditions::disabled);
    }

    public static boolean toBeEditable(AntWebElement element) {
        return toBeEditable(element, element.assertionTimeout());
    }

    public static boolean toBeEditable(AntWebElement element, Duration timeout) {
        return await("toBeEditable", element, timeout, ElementMatch.EDITABLE, (locator, millis) -> assertThat(locator).isEditable(
                new LocatorAssertions.IsEditableOptions().setTimeout(millis)));
    }

    public static boolean toBeNonEditable(AntWebElement element) {
        return toBeNonEditable(element, element.assertionTimeout());
    }

    public static boolean toBeNonEditable(AntWebElement element, Duration timeout) {
        return await("toBeNonEditable", element, timeout, ElementMatch.EDITABLE, (locator, millis) -> assertThat(locator).isEditable(
                new LocatorAssertions.IsEditableOptions().setEditable(false).setTimeout(millis)));
    }

    public static boolean toBeChecked(AntWebElement element) {
        return toBeChecked(element, element.assertionTimeout());
    }

    public static boolean toBeChecked(AntWebElement element, Duration timeout) {
        return await("toBeChecked", element, timeout, ElementMatch.CHECKABLE, (locator, millis) -> ElementConditions.checked(locator, millis, true));
    }

    public static boolean toBeUnchecked(AntWebElement element) {
        return toBeUnchecked(element, element.assertionTimeout());
    }

    public static boolean toBeUnchecked(AntWebElement element, Duration timeout) {
        return await("toBeUnchecked", element, timeout, ElementMatch.CHECKABLE, (locator, millis) -> ElementConditions.checked(locator, millis, false));
    }

    public static boolean toHaveText(AntWebElement element, String expected) {
        return toHaveText(element, expected, element.assertionTimeout());
    }

    public static boolean toHaveText(AntWebElement element, String expected, Duration timeout) {
        return await("toHaveText", element, timeout, (locator, millis) -> ElementConditions.text(locator, millis, expected));
    }

    public static boolean toHaveText(AntWebElement element, Pattern expected) {
        return toHaveText(element, expected, element.assertionTimeout());
    }

    public static boolean toHaveText(AntWebElement element, Pattern expected, Duration timeout) {
        return await("toHaveText", element, timeout, (locator, millis) -> ElementConditions.text(locator, millis, expected));
    }

    public static boolean toContainText(AntWebElement element, String expected) {
        return toContainText(element, expected, element.assertionTimeout());
    }

    public static boolean toContainText(AntWebElement element, String expected, Duration timeout) {
        return await("toContainText", element, timeout, (locator, millis) -> ElementConditions.textContains(locator, millis, expected));
    }

    public static boolean toHaveValue(AntWebElement element, String expected) {
        return toHaveValue(element, expected, element.assertionTimeout());
    }

    public static boolean toHaveValue(AntWebElement element, String expected, Duration timeout) {
        return await("toHaveValue", element, timeout, ElementMatch.VALUE, (locator, millis) -> ElementConditions.value(locator, millis, expected));
    }

    public static boolean toHaveValue(AntWebElement element, Pattern expected) {
        return toHaveValue(element, expected, element.assertionTimeout());
    }

    public static boolean toHaveValue(AntWebElement element, Pattern expected, Duration timeout) {
        return await("toHaveValue", element, timeout, ElementMatch.VALUE, (locator, millis) -> assertThat(locator).hasValue(expected,
                new LocatorAssertions.HasValueOptions().setTimeout(millis)));
    }

    public static boolean toHaveAttribute(AntWebElement element, String name, String expected) {
        return toHaveAttribute(element, name, expected, element.assertionTimeout());
    }

    public static boolean toHaveAttribute(AntWebElement element, String name, String expected, Duration timeout) {
        return await("toHaveAttribute", element, timeout, (locator, millis) -> ElementConditions.attribute(locator, millis, name, expected));
    }

    public static boolean toHaveAttribute(AntWebElement element, String name, Pattern expected) {
        return toHaveAttribute(element, name, expected, element.assertionTimeout());
    }

    public static boolean toHaveAttribute(AntWebElement element, String name, Pattern expected, Duration timeout) {
        return await("toHaveAttribute", element, timeout, (locator, millis) -> assertThat(locator).hasAttribute(name, expected,
                new LocatorAssertions.HasAttributeOptions().setTimeout(millis)));
    }

    public static boolean toHaveClass(AntWebElement element, String expected) {
        return toHaveClass(element, expected, element.assertionTimeout());
    }

    public static boolean toHaveClass(AntWebElement element, String expected, Duration timeout) {
        return await("toHaveClass", element, timeout, (locator, millis) -> assertThat(locator).hasClass(expected,
                new LocatorAssertions.HasClassOptions().setTimeout(millis)));
    }

    public static boolean toHaveCssProperty(AntWebElement element, String property, String expected) {
        return toHaveCssProperty(element, property, expected, element.assertionTimeout());
    }

    public static boolean toHaveCssProperty(AntWebElement element, String property, String expected, Duration timeout) {
        return await("toHaveCssProperty", element, timeout, (locator, millis) -> assertThat(locator).hasCSS(property, expected,
                new LocatorAssertions.HasCSSOptions().setTimeout(millis)));
    }

    public static boolean toHaveCount(ant.web.AntWebElements elements, int expected) {
        return toHaveCount(elements.asElement(), expected);
    }

    public static boolean toHaveCount(ant.web.AntWebElements elements, int expected, Duration timeout) {
        return toHaveCount(elements.asElement(), expected, timeout);
    }

    public static boolean toHaveCount(AntWebElement element, int expected) {
        return toHaveCount(element, expected, element.assertionTimeout());
    }

    public static boolean toHaveCount(AntWebElement element, int expected, Duration timeout) {
        return await("toHaveCount", element, timeout, ElementMatch.count(expected), (locator, millis) -> ElementConditions.count(locator, millis, expected));
    }

    public static boolean toBeClickable(AntWebElement element) {
        return toBeClickable(element, element.assertionTimeout());
    }

    public static boolean toBeClickable(AntWebElement element, Duration timeout) {
        return await("toBeClickable", element, timeout, ElementMatch.ACTION, (locator, millis) -> element.checkClickable(millis));
    }

    public static boolean toBeInViewport(AntWebElement element) {
        return toBeInViewport(element, 0, element.assertionTimeout());
    }

    public static boolean toBeInViewport(AntWebElement element, Duration timeout) {
        return toBeInViewport(element, 0, timeout);
    }

    public static boolean toBeInViewport(AntWebElement element, double minimumRatio) {
        return toBeInViewport(element, minimumRatio, element.assertionTimeout());
    }

    public static boolean toBeInViewport(AntWebElement element, double minimumRatio, Duration timeout) {
        if (!Double.isFinite(minimumRatio) || minimumRatio < 0 || minimumRatio > 1) {
            throw new IllegalArgumentException("Viewport intersection ratio must be between 0 and 1.");
        }
        return await("toBeInViewport", element, timeout, (locator, millis) -> assertThat(locator).isInViewport(
                new LocatorAssertions.IsInViewportOptions().setRatio(minimumRatio).setTimeout(millis)));
    }

    public static boolean toBeOutsideViewport(AntWebElement element) {
        return toBeOutsideViewport(element, element.assertionTimeout());
    }

    public static boolean toBeOutsideViewport(AntWebElement element, Duration timeout) {
        return await("toBeOutsideViewport", element, timeout, (locator, millis) -> assertThat(locator).not().isInViewport(
                new LocatorAssertions.IsInViewportOptions().setTimeout(millis)));
    }

    public static boolean scrollIntoView(AntWebElement element) {
        return scrollIntoView(element, element.assertionTimeout());
    }

    public static boolean scrollIntoView(AntWebElement element, Duration timeout) {
        return await("scrollIntoView", element, timeout, ElementMatch.ACTION, (locator, millis) -> element.scrollIntoView(millis));
    }

    public static boolean scrollBy(AntWebElement element, int deltaX, int deltaY) {
        return scrollBy(element, deltaX, deltaY, element.assertionTimeout());
    }

    public static boolean scrollBy(AntWebElement element, int deltaX, int deltaY, Duration timeout) {
        return await("scrollBy", element, timeout, ElementMatch.ACTION, (locator, millis) -> element.scrollBy(deltaX, deltaY, millis));
    }

    private static boolean awaitState(AntWebElement element, WaitForSelectorState state, Duration timeout) {
        return await(state.name(), element, timeout, ElementMatch.state(state), (locator, millis) -> ElementConditions.state(locator, millis, state));
    }

    private static boolean await(String name, AntWebElement element, Duration timeout, Operation operation) {
        return await(name, element, timeout, ElementMatch.ANY, operation);
    }

    private static boolean await(String name, AntWebElement element, Duration timeout, ElementMatch match, Operation operation) {
        return AntCore.measure(Kind.WAIT, name, element.displayName(), () -> evaluate(element, timeout, match, operation));
    }

    private static boolean evaluate(AntWebElement element, Duration timeout, ElementMatch match, Operation operation) {
        Locator locator = Objects.requireNonNull(element, "element").playwrightLocator();
        double millis = timeoutMillis(timeout);
        try {
            match.verify(element, locator, millis, operation);
            return true;
        } catch (TimeoutError conditionNotMet) {
            return false;
        } catch (AssertionFailedError conditionNotMet) {
            if (!ElementConditions.isConditionFailure(conditionNotMet)) {
                throw conditionNotMet;
            }
            return false;
        }
    }

}
