package ant.web;

import ant.assertions.AntAssert;
import ant.data.AntData;
import ant.junit.AntTest;
import ant.test.AntWebTest;
import static org.junit.jupiter.api.Assertions.*;

class BrowserControlsTest extends AntWebTest {
    static class Form extends AntComponent {
        @WebElement(value = "//input[@id='old'] | //input[@id='email']", type = AntType.XPATH)
        AntWebElement email;
    }

    @AntTest @AntData("data/public-page.json")
    void framesAndDialogs() {
        var page = web().context().page();
        page.playwrightPage().setContent("""
                <iframe id="outer" srcdoc="<iframe srcdoc='&lt;input id=email&gt;'></iframe>"></iframe>
                <button id="alert" onclick="alert('Saved')">Save</button>
                <button id="confirm" onclick="window.choice=confirm('Delete?')">Delete</button>
                <button id="prompt" onclick="window.answer=prompt('Name?')">Name</button>
                """);
        var frame = page.frame("#outer").frame("iframe");
        var form = frame.component(Form.class);
        form.email.inputValue("test@example.test");
        AntAssert.verifyValue(frame.element("Email", AntBy.css("#email")), "test@example.test");
        assertEquals("Saved", page.acceptAlert(page.element("Save", AntBy.css("#alert"))::clickElement));
        assertEquals("Delete?", page.dismissAlert(page.element("Delete", AntBy.css("#confirm"))::clickElement));
        assertEquals(false, page.playwrightPage().evaluate("window.choice"));
        assertEquals("Name?", page.answerPrompt("Ant", page.element("Name", AntBy.css("#prompt"))::clickElement));
        assertEquals("Ant", page.playwrightPage().evaluate("window.answer"));
    }

    @AntTest @AntData("data/public-page.json")
    void windowsAndPopups() {
        var context = web().context();
        var main = context.page();
        main.playwrightPage().setContent("""
                <title>Main</title><button onclick="window.open('about:blank', '_blank')">Open</button>
                """);
        var open = main.element("Open", AntBy.css("button"));
        var popup = main.popup(open::clickElement);
        popup.playwrightPage().setContent("<title>Details</title><h1>Details</h1>");
        assertEquals(2, context.windows().size());
        context.switchToWindow("Details");
        AntAssert.verifyText(context.page().element("Heading", AntBy.css("h1")), "Details");
        assertEquals("Main", context.switchToMainWindow().title());
        context.switchToWindow(1).close();
        assertTrue(popup.isClosed());
        assertEquals("Main", context.page().title());
        var second = context.waitForWindow(open::clickElement);
        second.close();
        assertEquals(1, context.windows().size());
    }
}
