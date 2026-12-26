package ant.web;

import ant.assertions.AntAssert;
import ant.data.AntData;
import ant.test.AntWebTest;
import ant.utils.AntUtils;
import ant.wait.AntWait;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class XPathVersionTest extends AntWebTest {
    private final ActionsPage actions = new ActionsPage();

    static final class ActionsPage extends AntWebPage {
        @WebElement("#toolbar") AntWebElement toolbar;

        @WebElement(value = "//button[@name={{PARAM1}}] | //a[@data-id='v2-{{PARAM1}}']"
                + " | //div[contains(normalize-space(.), {{PARAM2}})]",
                type = AntType.XPATH, within = "toolbar")
        AntWebElement buttonTemplate;

        @WebElement(value = "//button | //a", type = AntType.XPATH, within = "toolbar")
        AntWebElements allActions;

        @WebElement(value = "//section[@id={{PARAM1}}]", type = AntType.XPATH)
        AntWebElement section;

        @WebElement(value = ".//button[@name=\"{{PARAM2}}\"]", type = AntType.XPATH, within = "section")
        AntWebElements choices;
    }

    @Test
    @AntData("data/public-page.json")
    void prioritizesVisibleBranchesOverDomOrderAndRechecksOnEveryClick() {
        var page = web().context().page().playwrightPage();
        page.setContent("""
                <button name="save">Outside</button>
                <section id="toolbar" onclick="this.dataset.hit=event.target.id">
                  <div id="last">Lưu</div>
                  <a id="second" data-id="v2-save">Second</a>
                  <button name="save" hidden>Hidden</button>
                  <button name="save" id="first">First</button>
                  <button name="save" id="duplicate">Duplicate</button>
                </section>
                """);
        var target = actions.buttonTemplate.withParams("save", "Lưu");
        var toolbar = page.locator("#toolbar");
        AntAssert.verifyCount(actions.allActions, 4);
        AntAssert.verifyText(target, "First");
        target.clickElement();
        assertEquals("first", toolbar.getAttribute("data-hit"));
        page.evaluate("document.querySelectorAll('#toolbar button').forEach(b => b.hidden = true)");
        target.clickElement();
        assertEquals("second", toolbar.getAttribute("data-hit"));
        page.evaluate("document.querySelector('#second').style.visibility = 'hidden'");
        target.clickElement();
        assertEquals("last", toolbar.getAttribute("data-hit"));
        page.evaluate("document.querySelector('#last').hidden = true");
        assertTrue(AntWait.toBeInvisible(target));
        page.evaluate("setTimeout(() => document.querySelector('#first').hidden = false, 150)");
        assertTrue(AntWait.toBeVisible(target));
        AntAssert.verifyText(target, "First");
    }

    @Test
    @AntData("data/public-page.json")
    void clicksOnlyTheFirstActionableCandidateOnEachCall() {
        var page = web().context().page().playwrightPage();
        page.setContent("""
                <button name="save">Outside</button>
                <section id="toolbar">
                  <div id="third">Lưu</div>
                  <a id="second" data-id="v2-save">Backup</a>
                  <span style="position:relative;display:inline-block">
                    <button id="first" name="save" disabled>Primary</button>
                    <span id="cover" style="position:absolute;inset:0" hidden></span>
                  </span>
                </section>
                <script>
                  window.hits = [];
                  document.addEventListener('click', e => hits.push(e.target.id));
                </script>
                """);
        var target = actions.buttonTemplate.withParams("save", "Lưu");
        AntAssert.verifyDisabled(target);
        assertTrue(AntWait.toBeClickable(target));
        AntAssert.verifyClickable(target);
        assertEquals(0, page.evaluate("hits.length"));
        target.clickElement();
        assertEquals("second", page.evaluate("hits.join()"));
        page.evaluate("first.disabled = false; cover.hidden = false");
        target.clickElement();
        assertEquals("second,second", page.evaluate("hits.join()"));
        page.evaluate("second.style.pointerEvents = 'none'");
        target.clickElement();
        assertEquals("second,second,third", page.evaluate("hits.join()"));
        page.evaluate("cover.hidden = true");
        target.clickElement();
        assertEquals("second,second,third,first", page.evaluate("hits.join()"));
        AntAssert.verifyText(target, "Primary");
    }

    @Test
    @AntData("data/public-page.json")
    void waitsForEnabledFallbackAndTimesOutWithoutDispatching() {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("""
                <button id="one" disabled>One</button>
                <button id="two" disabled>Two</button>
                <script>window.hits = []; document.onclick = e => hits.push(e.target.id);</script>
                """);
        String paths = "//button[@id='one'] | //button[@id='two']";
        var target = tab.element("Save", AntBy.xpath(paths));
        assertFalse(AntWait.toBeClickable(target, java.time.Duration.ofMillis(250)));
        assertThrows(org.opentest4j.AssertionFailedError.class,
                () -> AntAssert.verifyClickable(target, java.time.Duration.ofMillis(250)));
        assertEquals(0, page.evaluate("hits.length"));
        page.evaluate("setTimeout(() => two.disabled = false, 150)");
        tab.element("Save", AntBy.xpath(paths)).clickElement();
        assertEquals("two", page.evaluate("hits.join()"));
    }

    @Test
    @AntData("data/public-page.json")
    void keepsQuotedPipesAndGroupedUnionsIntact() {
        var tab = web().context().page();
        tab.playwrightPage().setContent("<a>Fallback</a><button>A | B</button><button>Next</button>");
        var selector = tab.element("Choice", AntBy.xpath("//button[.={{PARAM1}}] | //a"));
        AntAssert.verifyText(selector.withParams("A | B"), "A | B");
        AntAssert.verifyText(tab.element("Choice", AntBy.xpath("//button[.='A | B'] | //a")), "A | B");
        AntAssert.verifyText(tab.element("Grouped", AntBy.xpath("(//button | //a)[1]")), "Fallback");
        assertThrows(IllegalArgumentException.class, () -> OrderedXPath.branches("//button | "));
    }

    @Test
    @AntData("data/public-page.json")
    void followsThreeVersionsWithoutChangingTemplate() {
        var page = web().context().page().playwrightPage();
        AntWebElement button = AntUtils.setWebElementByParam(actions.buttonTemplate, "save", "Lưu");
        var cancel = actions.buttonTemplate.withParams("cancel", "Hủy");
        String outside = "<a data-id='v2-save'>outside</a><div>Lưu</div>";
        page.setContent(outside + "<section id='toolbar'><button name='save'>V1</button><button name='cancel'>Cancel</button></section>");
        AntAssert.verifyText(button, "V1");
        AntAssert.verifyText(cancel, "Cancel");
        page.setContent(outside + "<section id='toolbar'><a data-id='v2-save'>V2</a></section>");
        assertTrue(AntWait.toBeVisible(button));
        AntAssert.verifyText(button, "V2");
        page.setContent(outside + "<section id='toolbar'><div onclick=\"this.innerText='Lưu xong'\">Lưu ngay</div></section>");
        button.clickElement();
        AntAssert.verifyText(button, "Lưu xong");
    }

    @Test
    @AntData("data/public-page.json")
    void bindsQuotedDataInParentAndListAndRejectsInvalidArguments() {
        var page = web().context().page().playwrightPage();
        page.setContent("<section id='tab-2'><button>First</button><button>Second</button></section>");
        String special = "O'Neil \"A\" | {{PARAM1}}";
        page.locator("button").last().evaluate("(el, value) => el.name = value", special);
        var matched = AntUtils.setWebElementByParam(actions.choices, "tab-2", special);
        AntAssert.verifyCount(matched, 1);
        AntAssert.verifyText(matched.first(), "Second");
        assertEquals(0, actions.choices.withParams("tab-2", "' or true() or '").size());
        assertThrows(IllegalStateException.class, actions.buttonTemplate::getText);
        assertThrows(IllegalArgumentException.class, () -> actions.buttonTemplate.withParams("save"));
        assertThrows(IllegalArgumentException.class, () -> actions.buttonTemplate.withParams("save", "Lưu", 3));
        assertThrows(IllegalArgumentException.class, () -> actions.buttonTemplate.withParams("save", null));
        assertThrows(IllegalArgumentException.class, () -> actions.toolbar.withParams("save"));
        var template = web().context().page().element("Invalid", AntBy.xpath("//a[@id={{PARAM0}}]"));
        assertThrows(IllegalArgumentException.class, () -> template.withParams(1));
    }
}
