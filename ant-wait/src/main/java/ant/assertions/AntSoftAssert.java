package ant.assertions;

import ant.core.AntCore;
import ant.web.internal.ElementConditions;
import ant.web.AntWebElement;
import ant.web.AntWebElements;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.MultipleFailuresError;

import java.time.Duration;
import java.util.regex.Pattern;

public final class AntSoftAssert {
    private AntSoftAssert() {}

    private static void check(Runnable assertion) {
        collect(assertion, false);
    }

    private static void checkElement(Runnable assertion) {
        collect(assertion, true);
    }

    private static void collect(Runnable assertion, boolean element) {
        var failures = AntCore.softFailures();
        try {
            assertion.run();
        } catch (AssertionFailedError error) {
            if (element && !ElementConditions.isConditionFailure(error)) throw error;
            failures.add(error);
        }
    }

    public static void assertAll() {
        var failures = AntCore.softFailures();
        if (!failures.isEmpty()) {
            var combined = new MultipleFailuresError("AntSoftAssert", failures);
            failures.clear();
            throw combined;
        }
    }

    public static void verifyCount(AntWebElements elements, int expected) {
        checkElement(() -> AntAssert.verifyCount(elements, expected));
    }

    public static void verifyCount(AntWebElements elements, int expected, Duration timeout) {
        checkElement(() -> AntAssert.verifyCount(elements, expected, timeout));
    }

    public static <T extends Comparable<? super T>> void verifyGreaterThan(T actual, T minimum) {
        check(() -> AntAssert.verifyGreaterThan(actual, minimum));
    }

    public static <T extends Comparable<? super T>> void verifyLessThan(T actual, T maximum) {
        check(() -> AntAssert.verifyLessThan(actual, maximum));
    }

    public static <T extends Comparable<? super T>> void verifyBetween(T actual, T minimum, T maximum) {
        check(() -> AntAssert.verifyBetween(actual, minimum, maximum));
    }

    public static void verifyContains(String actual, String fragment) {
        check(() -> AntAssert.verifyContains(actual, fragment));
    }

    public static void verifyMatchesRegex(String actual, String regex) {
        check(() -> AntAssert.verifyMatchesRegex(actual, regex));
    }

    public static void verifyNotEmpty(java.util.Collection<?> items) {
        check(() -> AntAssert.verifyNotEmpty(items));
    }

    public static void verifyListEquals(java.util.List<?> expected, java.util.List<?> actual) {
        check(() -> AntAssert.verifyListEquals(expected, actual));
    }

    public static <T extends Comparable<? super T>> void verifySortedAscending(java.util.List<T> values) {
        check(() -> AntAssert.verifySortedAscending(values));
    }

    public static <T extends Comparable<? super T>> void verifySortedDescending(java.util.List<T> values) {
        check(() -> AntAssert.verifySortedDescending(values));
    }

    public static void verifyTrue(boolean condition) {
        check(() -> AntAssert.verifyTrue(condition));
    }

    public static void verifyTrue(boolean condition, String message) {
        check(() -> AntAssert.verifyTrue(condition, message));
    }

    public static void verifyFalse(boolean condition) {
        check(() -> AntAssert.verifyFalse(condition));
    }

    public static void verifyFalse(boolean condition, String message) {
        check(() -> AntAssert.verifyFalse(condition, message));
    }

    public static void verifyEquals(Object expected, Object actual) {
        check(() -> AntAssert.verifyEquals(expected, actual));
    }

    public static void verifyEquals(Object expected, Object actual, String message) {
        check(() -> AntAssert.verifyEquals(expected, actual, message));
    }

    public static void verifyNotEquals(Object unexpected, Object actual) {
        check(() -> AntAssert.verifyNotEquals(unexpected, actual));
    }

    public static void verifyNotEquals(Object unexpected, Object actual, String message) {
        check(() -> AntAssert.verifyNotEquals(unexpected, actual, message));
    }

    public static void verifyNull(Object actual) {
        check(() -> AntAssert.verifyNull(actual));
    }

    public static void verifyNull(Object actual, String message) {
        check(() -> AntAssert.verifyNull(actual, message));
    }

    public static void verifyNotNull(Object actual) {
        check(() -> AntAssert.verifyNotNull(actual));
    }

    public static void verifyNotNull(Object actual, String message) {
        check(() -> AntAssert.verifyNotNull(actual, message));
    }

    public static void verifyPresent(AntWebElement element) {
        checkElement(() -> AntAssert.verifyPresent(element));
    }

    public static void verifyPresent(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyPresent(element, timeout));
    }

    public static void verifyNotPresent(AntWebElement element) {
        checkElement(() -> AntAssert.verifyNotPresent(element));
    }

    public static void verifyNotPresent(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyNotPresent(element, timeout));
    }

    public static void verifyVisible(AntWebElement element) {
        checkElement(() -> AntAssert.verifyVisible(element));
    }

    public static void verifyVisible(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyVisible(element, timeout));
    }

    public static void verifyInvisible(AntWebElement element) {
        checkElement(() -> AntAssert.verifyInvisible(element));
    }

    public static void verifyInvisible(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyInvisible(element, timeout));
    }

    public static void verifyEnabled(AntWebElement element) {
        checkElement(() -> AntAssert.verifyEnabled(element));
    }

    public static void verifyEnabled(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyEnabled(element, timeout));
    }

    public static void verifyDisabled(AntWebElement element) {
        checkElement(() -> AntAssert.verifyDisabled(element));
    }

    public static void verifyDisabled(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyDisabled(element, timeout));
    }

    public static void verifyChecked(AntWebElement element) {
        checkElement(() -> AntAssert.verifyChecked(element));
    }

    public static void verifyChecked(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyChecked(element, timeout));
    }

    public static void verifyUnchecked(AntWebElement element) {
        checkElement(() -> AntAssert.verifyUnchecked(element));
    }

    public static void verifyUnchecked(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyUnchecked(element, timeout));
    }

    public static void verifyClickable(AntWebElement element) {
        checkElement(() -> AntAssert.verifyClickable(element));
    }

    public static void verifyClickable(AntWebElement element, Duration timeout) {
        checkElement(() -> AntAssert.verifyClickable(element, timeout));
    }

    public static void verifyText(AntWebElement element, String expected) {
        checkElement(() -> AntAssert.verifyText(element, expected));
    }

    public static void verifyText(AntWebElement element, String expected, Duration timeout) {
        checkElement(() -> AntAssert.verifyText(element, expected, timeout));
    }

    public static void verifyText(AntWebElement element, Pattern expected) {
        checkElement(() -> AntAssert.verifyText(element, expected));
    }

    public static void verifyText(AntWebElement element, Pattern expected, Duration timeout) {
        checkElement(() -> AntAssert.verifyText(element, expected, timeout));
    }

    public static void verifyTextContains(AntWebElement element, String fragment) {
        checkElement(() -> AntAssert.verifyTextContains(element, fragment));
    }

    public static void verifyTextContains(AntWebElement element, String fragment, Duration timeout) {
        checkElement(() -> AntAssert.verifyTextContains(element, fragment, timeout));
    }

    public static void verifyValue(AntWebElement element, String expected) {
        checkElement(() -> AntAssert.verifyValue(element, expected));
    }

    public static void verifyValue(AntWebElement element, String expected, Duration timeout) {
        checkElement(() -> AntAssert.verifyValue(element, expected, timeout));
    }

    public static void verifyAttribute(AntWebElement element, String name, String expected) {
        checkElement(() -> AntAssert.verifyAttribute(element, name, expected));
    }

    public static void verifyAttribute(AntWebElement element, String name, String expected, Duration timeout) {
        checkElement(() -> AntAssert.verifyAttribute(element, name, expected, timeout));
    }

    public static void verifyCount(AntWebElement element, int expected) {
        checkElement(() -> AntAssert.verifyCount(element, expected));
    }

    public static void verifyCount(AntWebElement element, int expected, Duration timeout) {
        checkElement(() -> AntAssert.verifyCount(element, expected, timeout));
    }
}
