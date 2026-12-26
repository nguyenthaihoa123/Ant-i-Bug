package ant.web;

import ant.assertions.AntAssert;
import ant.data.AntData;
import ant.test.AntWebTest;
import ant.wait.AntWait;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class XPathActionTest extends AntWebTest {
    private final Form form = new Form();

    static final class Form extends AntWebPage {
        @WebElement(value = "//section[@id='old'] | //section[@id='new']", type = AntType.XPATH)
        AntWebElement panels;

        @WebElement(value = "input", within = "panels")
        AntWebElement input;
    }

    @Test @AntData("data/public-page.json")
    void fillsOnlyEditableFieldsAndSelectsAvailableValues() {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("""
                <section id="old"><input readonly value="original"></section>
                <section id="new"><input></section>
                <input id="blocked" disabled>
                <select id="one"><option>initial</option></select>
                <select id="two"><option>initial</option><option disabled>blue</option></select>
                <select id="three"><option>initial</option><option>blue</option></select>
                <script>
                  window.edits = []; window.changes = [];
                  document.oninput = e => edits.push(e.target.value);
                  document.onchange = e => changes.push(e.target.id);
                </script>
                """);
        form.input.inputValue("new value");
        assertEquals("original", page.locator("#old input").inputValue());
        assertEquals("new value", page.locator("#new input").inputValue());
        assertEquals("new value", page.evaluate("edits.join()"));
        var field = tab.element("Field", AntBy.xpath("//section | //input[@id='blocked'] | //section[@id='new']/input"));
        field.inputValue("updated");
        assertEquals("updated", page.locator("#new input").inputValue());
        var readable = tab.element("Read", AntBy.xpath("//section | //section[@id='old']/input"));
        assertEquals("original", readable.getInputValue());
        page.evaluate("changes.length = 0");
        var select = tab.element("Color", AntBy.xpath("//select[@id='one'] | //select[@id='two'] | //select[@id='three']"));
        select.selectOptionByValue("blue");
        assertEquals("initial", page.locator("#one").inputValue());
        assertEquals("initial", page.locator("#two").inputValue());
        assertEquals("blue", page.locator("#three").inputValue());
        assertEquals("three", page.evaluate("changes.filter(id => id).join()"));
    }

    @Test @AntData("data/public-page.json")
    void scrollsAndUsesFallbackOnChildActions() {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("""
                <section id="old"><button disabled>No</button></section>
                <section id="new" style="overflow:auto;height:80px">
                  <button onclick="this.textContent='Done'">Yes</button>
                  <div style="height:500px"></div>
                </section>
                """);
        var child = form.panels.findChild("button");
        AntAssert.verifyDisabled(child);
        assertTrue(AntWait.toBeClickable(child));
        child.clickElement();
        assertEquals("Done", page.locator("#new button").innerText());
        assertTrue(AntWait.scrollIntoView(form.panels));
        assertTrue(AntWait.scrollBy(form.panels, 0, 100));
        assertEquals(100, page.locator("#new").evaluate("el => el.scrollTop"));
    }

    @Test @AntData("data/public-page.json")
    void sortsAndPaginatesOnlyTheActionableTable() {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("""
                <table id="a">
                  <thead><tr><th style="pointer-events:none">Name</th></tr></thead>
                  <tbody><tr><td><button disabled>Next</button></td></tr></tbody>
                </table>
                <table id="b">
                  <thead><tr><th onclick="window.sorted=true">Name</th></tr></thead>
                  <tbody><tr><td><button onclick="window.hits++">Next</button></td></tr></tbody>
                </table>
                <script>window.hits = 0</script>
                """);
        var table = tab.element("Results", AntBy.xpath("//table[@id='a'] | //table[@id='b']"));
        table.sortBy("Name");
        assertEquals(true, page.evaluate("window.sorted"));
        table.nextPage("button");
        page.locator("#a th").evaluate("el => el.textContent = 'Old name'");
        page.evaluate("window.sorted = false");
        table.sortBy("Name");
        assertEquals(true, page.evaluate("window.sorted"));
        table.getCell(1, "Name").findChild("button").clickElement();
        table.findRow("Name", "Next").findChild("button").clickElement();
        assertEquals(3, page.evaluate("window.hits"));
    }
}
