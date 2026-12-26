package ant.web;

import ant.assertions.AntAssert;
import ant.assertions.AntSoftAssert;
import ant.core.AntCore;
import ant.data.AntData;
import ant.event.AntEvent;
import ant.event.AntListener;
import ant.test.AntWebTest;
import ant.wait.AntWait;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class MultiLocatorTest extends AntWebTest {
    private final Form form = new Form();

    static final class Form extends AntWebPage {
        @InjectComponent(within = "panel") Commands commands;
        @WebElement({"css=#missing", "testId=toolbar"}) AntWebElement panel;
        @WebElement(value = {"xpath=//button[@name={{PARAM1}}] | //a", "css=[data-action='{{PARAM1}}']",
                "testId={{PARAM1}}", "text=Save"}, within = "panel")
        AntWebElement save;
        @WebElement({"xpath=//textarea", "label=Email", "css=input[type=email]"}) AntWebElement email;
        @WebElement({"css=button", "testId=save"}) AntWebElements all;
    }

    static final class Commands extends AntComponent {
        @WebElement({"css=.primary", "xpath=//button[@id='MARK_SELECTOR']", "css=.backup"})
        AntWebElement submit;
    }

    @Test @AntData("data/public-page.json")
    void countsSelectionsOnceAcrossComponentReplacementsAndTimeouts() {
        var page = web().context().page().playwrightPage();
        page.setContent("""
                <button class="primary">outside</button>
                <section data-testid="toolbar">
                  <button class="primary" disabled></button><button class="primary" id="second"></button>
                  <button class="backup" id="backup"></button>
                </section>
                <script>window.hits=[];document.onclick=e=>hits.push(e.target.id)</script>
                """);
        var events = new ArrayList<AntEvent>();
        var button = form.commands.submit;
        try (var registration = AntCore.events().subscribe(e -> {
            if (e.kind() == AntEvent.Kind.LOCATOR) events.add(e);
        })) {
            assertEquals(new AntLocatorStats(0, 0, 0), AntLocatorStats.current());
            button.clickElement();
            page.locator("#second").evaluate("e => e.remove()");
            button.clickElement();
            page.locator(".primary:disabled").evaluate("e => {e.disabled=false;e.id='first'}");
            button.clickElement();
            page.locator("section button").evaluateAll("els => els.forEach(e => e.hidden=true)");
            assertFalse(AntWait.toBeClickable(button, Duration.ofMillis(300)));
        }
        assertEquals("second,backup,first", page.evaluate("hits.join()"));
        assertEquals(new AntLocatorStats(1, 2, 1), AntLocatorStats.current());
        assertEquals(4, events.size());
        assertTrue(events.getFirst().target().contains("match=1 DISABLED"));
        assertTrue(events.getFirst().target().contains("match=2 SELECTED"));
        assertTrue(events.get(1).target().contains("NOT_FOUND"));
        assertTrue(events.getLast().target().contains("HIDDEN"));
        assertFalse(events.toString().contains("MARK_SELECTOR"));
    }

    @Test @AntData("data/public-page.json")
    void usesOrderedAlternativesAcrossTypesAndReevaluates() throws Exception {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("""
                <button data-action="save">Outside</button>
                <div data-testid="toolbar" onclick="this.dataset.hit=event.target.id">
                  <button id="fallback" data-testid="save">Save</button>
                  <button id="preferred" data-action="save">Confirm</button>
                  <button name="save" disabled>Legacy</button>
                  <a hidden>Old</a>
                </div>
                <textarea readonly></textarea><label>Email<input type="email"></label>
                """);
        var button = form.save.withParams("save");
        var events = new ArrayList<AntEvent>();
        AntListener listener = events::add;
        try (var registration = AntCore.events().subscribe(listener)) {
            button.clickElement();
        }
        assertTrue(events.stream().anyMatch(e -> e.kind() == AntEvent.Kind.LOCATOR
                && e.target().contains("DISABLED") && e.target().contains("SELECTED")));
        var panel = page.locator("[data-testid=toolbar]");
        assertEquals("preferred", panel.getAttribute("data-hit"));
        AntAssert.verifyCount(form.all, 4);
        assertTrue(AntWait.toHaveText(button, "Save"));
        AntSoftAssert.verifyText(button, "Confirm");
        form.email.inputValue("ant@example.test");
        AntAssert.verifyValue(form.email, "ant@example.test");
        page.locator("#preferred").evaluate("e => e.remove()");
        button.clickElement();
        assertEquals("fallback", panel.getAttribute("data-hit"));
        var dynamic = tab.element("choice", AntLocator.any("testId=absent", "text=Save"));
        assertEquals("Save", dynamic.getText());
        assertFalse(AntWait.toBeClickable(tab.element("blocked", AntLocator.any(
                "css=#missing", "css=a", "css=button[disabled]")), Duration.ofMillis(250)));
    }

    @Test @AntData("data/public-page.json")
    void formActionsAndAssertions() {
        var tab = web().context().page();
        tab.playwrightPage().setContent("""
                <input type="checkbox" disabled><input type="checkbox" id="ok">
                <input type="radio" id="choice">
                <select id="old"><option>A</option></select>
                <select id="new"><option>One</option><option>Two</option></select>
                """);
        var box = tab.element("checkbox", AntLocator.any("xpath=//input[@disabled]", "css=#ok"));
        box.checkElement();
        AntAssert.verifyChecked(box);
        box.uncheckElement();
        assertFalse(tab.playwrightPage().locator("#ok").isChecked());
        var radio = tab.element("radio", AntLocator.any("css=#ok", "css=#choice"));
        radio.selectRadio();
        AntAssert.verifyChecked(radio);
        var select = tab.element("select", AntLocator.any("css=#old", "xpath=//select[@id='new']"));
        select.selectOptionByText("Two");
        var current = tab.element("new", AntBy.css("#new"));
        AntAssert.verifyEquals("Two", current.getSelectedText());
        select.selectOptionByIndex(1);
        AntSoftAssert.verifyListEquals(java.util.List.of("One", "Two"), current.getAllOptions());
        AntAssert.verifyNotEmpty(current.getAllOptions());
        AntAssert.verifyGreaterThan(2, 1);
        AntAssert.verifyLessThan(1, 2);
        AntSoftAssert.verifyBetween(2, 1, 2);
        AntSoftAssert.verifyContains("Two", "wo");
        AntSoftAssert.verifyMatchesRegex("Two", "T.*");
        AntSoftAssert.verifySortedAscending(java.util.List.of(1, 1, 2));
        AntAssert.verifySortedDescending(java.util.List.of(3, 2, 1));
        assertThrows(AssertionError.class, () -> AntAssert.verifySortedAscending(java.util.List.of(2, 1)));
    }

    @Test @AntData("data/public-page.json")
    void pollsCustomConditionWithoutSwallowingErrors() {
        var counter = new java.util.concurrent.atomic.AtomicInteger();
        assertTrue(AntWait.until(() -> counter.incrementAndGet() == 3,
                Duration.ofSeconds(1), Duration.ofMillis(5)));
        assertFalse(AntWait.until(() -> false, Duration.ofMillis(25)));
        assertThrows(IllegalStateException.class, () -> AntWait.until(() -> { throw new IllegalStateException(); }));
    }
}
