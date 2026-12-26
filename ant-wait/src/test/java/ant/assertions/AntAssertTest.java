package ant.assertions;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AntAssertTest {
    @Test
    void customMessagesAreNotParsedAsBrowserErrors() {
        try (var scope = ant.core.AntCore.start("data", ant.config.AntConfig.load(getClass()))) {
            AntSoftAssert.verifyTrue(false, "validation\nError: invalid field");
            AntSoftAssert.verifyNull(1);
            var failure = assertThrows(org.opentest4j.MultipleFailuresError.class, AntSoftAssert::assertAll);
            assertEquals(2, failure.getFailures().size());
            AntSoftAssert.assertAll();
        }
    }

    @Test
    void verifiesBooleanConditionsWithOptionalMessages() {
        AntAssert.verifyTrue(true);
        AntAssert.verifyFalse(false);

        var trueFailure = assertThrows(AssertionFailedError.class,
                () -> AntAssert.verifyTrue(false, "Session must be active"));
        assertEquals("Session must be active", trueFailure.getMessage());
        assertEquals(true, trueFailure.getExpected().getValue());
        assertEquals(false, trueFailure.getActual().getValue());

        var falseFailure = assertThrows(AssertionFailedError.class, () -> AntAssert.verifyFalse(true));
        assertEquals(false, falseFailure.getExpected().getValue());
        assertEquals(true, falseFailure.getActual().getValue());
    }

    @Test
    void comparesJavaValuesAndNestedArrays() {
        AntAssert.verifyEquals(new Object[]{new int[]{1, 2}, "test"}, new Object[]{new int[]{1, 2}, "test"});
        AntAssert.verifyNotEquals(new int[]{1, 2}, new int[]{2, 1});

        var failure = assertThrows(AssertionFailedError.class,
                () -> AntAssert.verifyEquals(200, 403, "Login response status"));
        assertEquals("Login response status", failure.getMessage());
        assertEquals(200, failure.getExpected().getValue());
        assertEquals(403, failure.getActual().getValue());
        assertThrows(AssertionFailedError.class, () -> AntAssert.verifyNotEquals(new int[]{1}, new int[]{1}));
    }

    @Test
    void verifiesNullValues() {
        AntAssert.verifyNull(null);
        AntAssert.verifyNotNull("name");
        AntAssert.verifyEquals(null, null);

        var nullFailure = assertThrows(AssertionFailedError.class,
                () -> AntAssert.verifyNull("value", "Unexpected field"));
        assertTrue(nullFailure.isExpectedDefined());
        assertEquals(null, nullFailure.getExpected().getValue());
        assertEquals("value", nullFailure.getActual().getValue());

        var notNullFailure = assertThrows(AssertionFailedError.class,
                () -> AntAssert.verifyNotNull(null, "Account is required"));
        assertEquals("Account is required", notNullFailure.getMessage());
        assertTrue(notNullFailure.isActualDefined());
        assertEquals(null, notNullFailure.getActual().getValue());
    }
}
