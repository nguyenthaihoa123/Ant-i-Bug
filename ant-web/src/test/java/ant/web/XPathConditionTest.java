package ant.web;

import ant.assertions.AntAssert;
import ant.assertions.AntSoftAssert;
import ant.core.AntCore;
import ant.data.AntData;
import ant.test.AntWebTest;
import ant.wait.AntWait;
import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.MultipleFailuresError;

import java.time.Duration;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class XPathConditionTest extends AntWebTest {
    private static final Duration SHORT = Duration.ofMillis(250);

    @Test @AntData("data/public-page.json")
    void mixedConditionsShareDeadlineAndSoftChecksPropagateStrictErrors() {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("<span>old</span><input value='ready'><input value='other'>");
        var field = tab.element("mixed", AntLocator.any("css=span", "xpath=//input", "testId=missing"));
        assertTrue(AntWait.toHaveValue(field, "other"));
        AntAssert.verifyValue(field, "other");
        AntSoftAssert.verifyValue(field, "other");
        assertTrue(AntCore.softFailures().isEmpty());
        assertFalse(AntWait.toHaveValue(field, "missing", SHORT));
        assertThrows(AssertionFailedError.class, () -> AntAssert.verifyValue(field, "missing", SHORT));
        AntSoftAssert.verifyValue(field, "missing", SHORT);
        AntSoftAssert.verifyCount(field, 5, SHORT);
        var duplicate = new AntWebElement(page.locator("input"));
        var strict = assertThrows(AssertionFailedError.class, () -> AntSoftAssert.verifyText(duplicate, "x", SHORT));
        assertTrue(strict.getMessage().contains("strict mode violation"));
        assertEquals(2, assertThrows(MultipleFailuresError.class, AntSoftAssert::assertAll).getFailures().size());
        assertTrue(AntCore.softFailures().isEmpty());
    }

    private AntWebElement target(String xpath) {
        return web().context().page().element("Versioned", AntBy.xpath(xpath));
    }

    @Test @AntData("data/public-page.json")
    void searchesByConditionAndRecordsOnlyFinalFailures() {
        var page = web().context().page().playwrightPage();
        page.setContent("""
                <button disabled>Old</button>
                <button>Other</button>
                <a class="current" data-version="v2" style="color:red">New page</a>
                <div hidden>Secret</div>
                """);
        var link = target("//button | //a | //div");
        assertTrue(AntWait.toBeEnabled(link));
        assertTrue(AntWait.toBeDisabled(link));
        assertTrue(AntWait.toContainText(link, "page"));
        assertTrue(AntWait.toHaveText(link, Pattern.compile("New.*")));
        assertTrue(AntWait.toHaveClass(link, "current"));
        assertTrue(AntWait.toHaveCssProperty(link, "color", "rgb(255, 0, 0)"));
        assertTrue(AntWait.toHaveAttribute(link, "data-version", Pattern.compile("v[0-9]")));
        assertTrue(AntWait.toHaveCount(link, 2));
        AntAssert.verifyCount(link, 1);
        AntAssert.verifyText(link, "Other");
        AntAssert.verifyTextContains(link, "page");
        AntAssert.verifyAttribute(link, "data-version", "v2");
        AntSoftAssert.verifyEnabled(link);
        AntSoftAssert.verifyText(link, "New page");
        AntSoftAssert.verifyAttribute(link, "data-version", "v2");
        assertTrue(AntCore.softFailures().isEmpty());
        assertFalse(AntWait.toHaveText(link, "Secret", SHORT));
        assertThrows(AssertionFailedError.class, () -> AntAssert.verifyText(link, "missing", SHORT));
        AntSoftAssert.verifyText(link, "missing", SHORT);
        var error = assertThrows(MultipleFailuresError.class, AntSoftAssert::assertAll);
        assertEquals(1, error.getFailures().size());
        page.evaluate("setTimeout(() => document.querySelector('a').textContent = 'Ready', 180)");
        assertTrue(AntWait.toHaveText(link, "Ready"));
    }

    @Test @AntData("data/public-page.json")
    void distinguishesHiddenFromDetachedIncludingMissingFirstBranch() {
        var page = web().context().page().playwrightPage();
        page.setContent("<div hidden>hidden</div><a>active</a>");
        var item = target("//missing | //div | //a");
        assertFalse(AntWait.toBeInvisible(item, SHORT));
        assertFalse(AntWait.toHaveCount(item, 0, SHORT));
        assertThrows(AssertionFailedError.class, () -> AntAssert.verifyInvisible(item, SHORT));
        page.evaluate("document.querySelector('a').remove()");
        assertTrue(AntWait.toBeInvisible(item));
        assertTrue(AntWait.toBeAttached(item));
        assertFalse(AntWait.toBeDetached(item, SHORT));
        AntAssert.verifyPresent(item);
        AntSoftAssert.verifyInvisible(item);
        assertThrows(AssertionFailedError.class, () -> AntAssert.verifyNotPresent(item, SHORT));
        page.evaluate("document.querySelector('div').remove()");
        assertTrue(AntWait.toBeDetached(item));
        AntAssert.verifyNotPresent(item);
        AntSoftAssert.verifyCount(item, 0);
    }

    @Test @AntData("data/public-page.json")
    void checksFormControlsAndViewportAcrossVersions() {
        var page = web().context().page().playwrightPage();
        page.setContent("""
                <span>Old label</span>
                <input readonly value="old">
                <textarea>updated</textarea>
                <input type="checkbox">
                <input type="checkbox" checked>
                <footer style="margin-top:3000px">bottom</footer>
                """);
        var field = target("//span | //input[@readonly] | //textarea");
        assertTrue(AntWait.toBeEditable(field));
        assertTrue(AntWait.toBeNonEditable(field));
        assertTrue(AntWait.toHaveValue(field, Pattern.compile("upd.*")));
        AntAssert.verifyValue(field, "updated");
        AntSoftAssert.verifyValue(field, "updated");
        var box = target("//span | //input[@type='checkbox']");
        assertTrue(AntWait.toBeChecked(box));
        assertTrue(AntWait.toBeUnchecked(box));
        AntAssert.verifyChecked(box);
        AntSoftAssert.verifyUnchecked(box);
        assertTrue(AntWait.toBeInViewport(target("//footer | //span")));
        assertTrue(AntWait.toBeOutsideViewport(target("//span | //footer")));
    }
}
