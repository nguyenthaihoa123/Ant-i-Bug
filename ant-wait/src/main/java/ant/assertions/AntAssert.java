package ant.assertions;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;

import ant.web.AntWebElement;
import ant.web.ElementMatch;
import ant.web.ElementMatch.Operation;
import ant.web.internal.ElementConditions;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.ValueWrapper;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

import static ant.web.internal.ElementConditions.timeoutMillis;

public final class AntAssert {
    private AntAssert() {
    }

    private static <T extends Comparable<? super T>> boolean ordered(java.util.List<T> values, boolean descending) {
        for (int i = 1; i < values.size(); i++) {
            int diff = values.get(i - 1).compareTo(values.get(i));
            if (descending ? diff < 0 : diff > 0) return false;
        }
        return true;
    }

    public static <T extends Comparable<? super T>> void verifyGreaterThan(T actual, T minimum) {
        AntCore.run(Kind.ASSERT, "verifyGreaterThan", "", () -> {
            if (!(actual.compareTo(minimum) > 0)) throw new AssertionFailedError("Expected a greater value");
        });
    }

    public static <T extends Comparable<? super T>> void verifyLessThan(T actual, T maximum) {
        AntCore.run(Kind.ASSERT, "verifyLessThan", "", () -> {
            if (!(actual.compareTo(maximum) < 0)) throw new AssertionFailedError("Expected a smaller value");
        });
    }

    public static <T extends Comparable<? super T>> void verifyBetween(T actual, T minimum, T maximum) {
        AntCore.run(Kind.ASSERT, "verifyBetween", "", () -> {
            if (!(actual.compareTo(minimum) >= 0 && actual.compareTo(maximum) <= 0)) throw new AssertionFailedError("Value outside inclusive range");
        });
    }

    public static void verifyContains(String actual, String fragment) {
        AntCore.run(Kind.ASSERT, "verifyContains", "", () -> {
            if (!(actual != null && actual.contains(fragment))) throw new AssertionFailedError("Missing text fragment");
        });
    }

    public static void verifyMatchesRegex(String actual, String regex) {
        AntCore.run(Kind.ASSERT, "verifyMatchesRegex", "", () -> {
            if (!(actual != null && actual.matches(regex))) throw new AssertionFailedError("Text does not match pattern");
        });
    }

    public static void verifyNotEmpty(java.util.Collection<?> items) {
        AntCore.run(Kind.ASSERT, "verifyNotEmpty", "", () -> {
            if (!(items != null && !items.isEmpty())) throw new AssertionFailedError("Expected a nonempty collection");
        });
    }

    public static void verifyListEquals(java.util.List<?> expected, java.util.List<?> actual) {
        AntCore.run(Kind.ASSERT, "verifyListEquals", "", () -> {
            if (!(Objects.equals(expected, actual))) throw new AssertionFailedError("Lists differ");
        });
    }

    public static <T extends Comparable<? super T>> void verifySortedAscending(java.util.List<T> values) {
        AntCore.run(Kind.ASSERT, "verifySortedAscending", "", () -> {
            if (!(ordered(values, false))) throw new AssertionFailedError("Expected ascending order");
        });
    }

    public static <T extends Comparable<? super T>> void verifySortedDescending(java.util.List<T> values) {
        AntCore.run(Kind.ASSERT, "verifySortedDescending", "", () -> {
            if (!(ordered(values, true))) throw new AssertionFailedError("Expected descending order");
        });
    }

    public static void verifyTrue(boolean condition) {
        verifyTrue(condition, "Expected the condition to be true.");
    }

    public static void verifyTrue(boolean condition, String message) {
        verifyEquals(true, condition, message);
    }

    public static void verifyFalse(boolean condition) {
        verifyFalse(condition, "Expected the condition to be false.");
    }

    public static void verifyFalse(boolean condition, String message) {
        verifyEquals(false, condition, message);
    }

    public static void verifyEquals(Object expected, Object actual) {
        verifyEquals(expected, actual, "Expected equal values.");
    }

    public static void verifyEquals(Object expected, Object actual, String message) {
        AntCore.run(Kind.ASSERT, "verifyEquals", "", () -> {
            if (!Objects.deepEquals(expected, actual)) {
                throw new AssertionFailedError(message, expected, actual);
            }
        });
    }

    public static void verifyNotEquals(Object unexpected, Object actual) {
        verifyNotEquals(unexpected, actual, "Expected different values.");
    }

    public static void verifyNotEquals(Object unexpected, Object actual, String message) {
        AntCore.run(Kind.ASSERT, "verifyNotEquals", "", () -> {
            if (Objects.deepEquals(unexpected, actual)) {
                String differentValue = "a value other than " + ValueWrapper.create(unexpected).getStringRepresentation();
                throw new AssertionFailedError(message, differentValue, actual);
            }
        });
    }

    public static void verifyNull(Object actual) {
        verifyNull(actual, "Expected a null value.");
    }

    public static void verifyNull(Object actual, String message) {
        verifyEquals(null, actual, message);
    }

    public static void verifyNotNull(Object actual) {
        verifyNotNull(actual, "Expected a non-null value.");
    }

    public static void verifyNotNull(Object actual, String message) {
        AntCore.run(Kind.ASSERT, "verifyNotNull", "", () -> {
            if (actual == null) {
                throw new AssertionFailedError(message, "a non-null value", null);
            }
        });
    }

    public static void verifyPresent(AntWebElement element) {
        verifyPresent(element, element.assertionTimeout());
    }

    public static void verifyPresent(AntWebElement element, Duration timeout) {
        verifyElement("verifyPresent", element, timeout, ElementMatch.ATTACHED,
                (locator, millis) -> ElementConditions.state(locator, millis, WaitForSelectorState.ATTACHED));
    }

    public static void verifyNotPresent(AntWebElement element) {
        verifyNotPresent(element, element.assertionTimeout());
    }

    public static void verifyNotPresent(AntWebElement element, Duration timeout) {
        verifyElement("verifyNotPresent", element, timeout, ElementMatch.DETACHED,
                (locator, millis) -> ElementConditions.state(locator, millis, WaitForSelectorState.DETACHED));
    }

    public static void verifyVisible(AntWebElement element) {
        verifyVisible(element, element.assertionTimeout());
    }

    public static void verifyVisible(AntWebElement element, Duration timeout) {
        verifyElement("verifyVisible", element, timeout, ElementMatch.VISIBLE,
                (locator, millis) -> ElementConditions.state(locator, millis, WaitForSelectorState.VISIBLE));
    }

    public static void verifyInvisible(AntWebElement element) {
        verifyInvisible(element, element.assertionTimeout());
    }

    public static void verifyInvisible(AntWebElement element, Duration timeout) {
        verifyElement("verifyInvisible", element, timeout, ElementMatch.HIDDEN,
                (locator, millis) -> ElementConditions.state(locator, millis, WaitForSelectorState.HIDDEN));
    }

    public static void verifyEnabled(AntWebElement element) {
        verifyEnabled(element, element.assertionTimeout());
    }

    public static void verifyEnabled(AntWebElement element, Duration timeout) {
        verifyElement("verifyEnabled", element, timeout, ElementConditions::enabled);
    }

    public static void verifyDisabled(AntWebElement element) {
        verifyDisabled(element, element.assertionTimeout());
    }

    public static void verifyDisabled(AntWebElement element, Duration timeout) {
        verifyElement("verifyDisabled", element, timeout, ElementConditions::disabled);
    }

    public static void verifyChecked(AntWebElement element) {
        verifyChecked(element, element.assertionTimeout());
    }

    public static void verifyChecked(AntWebElement element, Duration timeout) {
        verifyElement("verifyChecked", element, timeout, ElementMatch.CHECKABLE,
                (locator, millis) -> ElementConditions.checked(locator, millis, true));
    }

    public static void verifyUnchecked(AntWebElement element) {
        verifyUnchecked(element, element.assertionTimeout());
    }

    public static void verifyUnchecked(AntWebElement element, Duration timeout) {
        verifyElement("verifyUnchecked", element, timeout, ElementMatch.CHECKABLE,
                (locator, millis) -> ElementConditions.checked(locator, millis, false));
    }

    public static void verifyClickable(AntWebElement element) {
        verifyClickable(element, element.assertionTimeout());
    }

    public static void verifyClickable(AntWebElement element, Duration timeout) {
        verifyElement("verifyClickable", element, timeout, ElementMatch.ACTION, (locator, millis) -> element.checkClickable(millis));
    }

    public static void verifyText(AntWebElement element, String expected) {
        verifyText(element, expected, element.assertionTimeout());
    }

    public static void verifyText(AntWebElement element, String expected, Duration timeout) {
        verifyElement("verifyText", element, timeout,
                (locator, millis) -> ElementConditions.text(locator, millis, expected));
    }

    public static void verifyText(AntWebElement element, Pattern expected) {
        verifyText(element, expected, element.assertionTimeout());
    }

    public static void verifyText(AntWebElement element, Pattern expected, Duration timeout) {
        verifyElement("verifyText", element, timeout,
                (locator, millis) -> ElementConditions.text(locator, millis, expected));
    }

    public static void verifyTextContains(AntWebElement element, String fragment) {
        verifyTextContains(element, fragment, element.assertionTimeout());
    }

    public static void verifyTextContains(AntWebElement element, String fragment, Duration timeout) {
        verifyElement("verifyTextContains", element, timeout,
                (locator, millis) -> ElementConditions.textContains(locator, millis, fragment));
    }

    public static void verifyValue(AntWebElement element, String expected) {
        verifyValue(element, expected, element.assertionTimeout());
    }

    public static void verifyValue(AntWebElement element, String expected, Duration timeout) {
        verifyElement("verifyValue", element, timeout, ElementMatch.VALUE,
                (locator, millis) -> ElementConditions.value(locator, millis, expected));
    }

    public static void verifyAttribute(AntWebElement element, String name, String expected) {
        verifyAttribute(element, name, expected, element.assertionTimeout());
    }

    public static void verifyAttribute(AntWebElement element, String name, String expected, Duration timeout) {
        verifyElement("verifyAttribute", element, timeout,
                (locator, millis) -> ElementConditions.attribute(locator, millis, name, expected));
    }

    public static void verifyCount(ant.web.AntWebElements elements, int expected) {
        verifyCount(elements.asElement(), expected);
    }

    public static void verifyCount(ant.web.AntWebElements elements, int expected, Duration timeout) {
        verifyCount(elements.asElement(), expected, timeout);
    }

    public static void verifyCount(AntWebElement element, int expected) {
        verifyCount(element, expected, element.assertionTimeout());
    }

    public static void verifyCount(AntWebElement element, int expected, Duration timeout) {
        verifyElement("verifyCount", element, timeout, ElementMatch.count(expected),
                (locator, millis) -> ElementConditions.count(locator, millis, expected));
    }

    private static void verifyElement(String check, AntWebElement element, Duration timeout, Operation operation) {
        verifyElement(check, element, timeout, ElementMatch.ANY, operation);
    }

    private static void verifyElement(String check, AntWebElement element, Duration timeout, ElementMatch match, Operation operation) {
        AntCore.run(Kind.ASSERT, check, element.displayName(), () -> checkElement(check, element, timeout, match, operation));
    }

    private static void checkElement(String check, AntWebElement element, Duration timeout, ElementMatch match, Operation operation) {
        Locator locator = Objects.requireNonNull(element, "element").playwrightLocator();
        String target = element.displayName().isBlank() ? locator.toString() : element.displayName() + " " + locator;
        double millis = timeoutMillis(timeout);
        try {
            match.verify(element, locator, millis, operation);
        } catch (TimeoutError timeoutError) {
            throw new AssertionFailedError(describeFailure(check, target, millis, timeoutError), timeoutError);
        } catch (AssertionFailedError failure) {
            if (!ElementConditions.isConditionFailure(failure)) {
                throw failure;
            }

            String message = describeFailure(check, target, millis, failure);
            if (failure.isExpectedDefined() && failure.isActualDefined()) {
                throw new AssertionFailedError(message, failure.getExpected(), failure.getActual(), failure);
            }
            throw new AssertionFailedError(message, failure);
        }
    }

    private static String describeFailure(String check, String target, double millis, Throwable cause) {
        return check + " failed for " + target + " with a timeout of " + (long) millis + " ms."
                + System.lineSeparator() + cause.getMessage();
    }

}
