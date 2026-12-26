package ant.web;

import ant.data.AntData;
import ant.data.AntMapData;
import ant.junit.AntTest;
import ant.test.AntWebTest;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.TimeoutError;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class WebActionsTest extends AntWebTest {
    private AntPage tab() { return web().context().page(); }
    private AntWebElement find(String paths) { return tab().element("Candidate", AntBy.xpath(paths)); }

    @AntTest @AntData("data/dynamic.json")
    void networkAndStorage() {
        var page = tab();
        page.open("/login");
        var store = page.storage();
        String id = AntMapData.mapData("#id");
        store.local().set("record", id);
        store.session().set("record", "tab");
        assertEquals(id, store.local().get("record"));
        assertEquals("tab", store.session().get("record"));
        store.setCookie("example", "hello");
        assertEquals("hello", store.getCookie("example"));
        var bridge = web().context().cookies("https://ant-login.test", "example");
        assertThrows(IllegalArgumentException.class,
                () -> bridge.toApi(ant.api.AntAPI.at("https://another.test").get("/")));
        assertThrows(IllegalStateException.class, () -> web().context().cookies("https://ant-login.test", "missing")
                .toApi(ant.api.AntAPI.at("https://ant-login.test").get("/")));
        store.removeCookie("example");
        assertNull(store.getCookie("example"));
        store.local().remove("record");
        store.session().clear();
        assertNull(store.local().get("record"));
        assertNull(store.session().get("record"));

        page.javaScript().execute("""
                () => {
                  document.body.innerHTML = '<button disabled>Old</button><button id="send">Send</button>';
                  document.querySelector('#send').onclick = () => fetch('/api/demo?x=1');
                }
                """);
        var button = find("//button[@disabled] | //button[@id='send']");
        var network = page.network();
        var seen = new ArrayList<String>();
        try (var mock = network.mockJson("**/api/demo*", 201, "{\"ok\":true}");
             var listener = network.onRequest(r -> seen.add(r.method()))) {
            var response = network.waitForResponse("GET", "/api/demo", button::clickElement);
            assertEquals(201, response.status());
            assertEquals("{\"ok\":true}", response.text());
            assertTrue(seen.contains("GET"));
        }
        int before = seen.size();
        assertEquals(404, network.waitForResponse("GET", "/api/demo", button::clickElement).status());
        assertEquals(before, seen.size());
        assertEquals("GET", network.waitForRequest("GET", "/api/demo", button::clickElement).method());
    }

    @AntTest @AntData("data/dynamic.json")
    void files(@TempDir Path directory) throws Exception {
        tab().playwrightPage().setContent("""
                <input type="file" disabled id="old"><input type="file" id="single">
                <input type="file" multiple id="multi">
                <button disabled>Old</button><button onclick="document.querySelector('#single').click()">Choose</button>
                <a id="bad" style="pointer-events:none">Old</a>
                <a id="download" download="ant.txt" href="data:text/plain,Hello%20Ant">Download</a>
                <script>
                  window.fileEvents = [];
                  for (const kind of ['input', 'change'])
                    document.addEventListener(kind, e => fileEvents.push(e.target.id + ':' + kind));
                </script>
                """);
        var a = Files.writeString(directory.resolve("a.txt"), "A");
        var b = Files.writeString(directory.resolve("b.txt"), "B");
        var files = find("//input[@id='old'] | //input[@id='single'] | //input[@id='multi']");
        files.uploadFiles(a, b);
        assertEquals(2, tab().javaScript().execute("document.querySelector('#multi').files.length"));
        files.clearFiles();
        assertEquals(0, tab().javaScript().execute("document.querySelector('#multi').files.length"));
        assertEquals("multi:input,multi:change,multi:input,multi:change",
                tab().javaScript().execute("fileEvents.join()"));
        tab().upload().chooseFiles(find("//button[@disabled] | //button[2]")::clickElement, a);
        assertEquals("a.txt", tab().javaScript().execute("document.querySelector('#single').files[0].name"));
        var file = tab().download(find("//a[@id='bad'] | //a[@id='download']"))
                .verifyFileName("ant.txt").verifyNotEmpty().saveTo(directory);
        assertEquals("Hello Ant", Files.readString(file));
    }

    @AntTest @AntData("data/dynamic.json")
    void inputMouseAndScript() {
        var page = tab();
        page.playwrightPage().setContent("""
                <input id="old" disabled><input id="new">
                <button style="pointer-events:none">Old</button>
                <button id="target" onmouseenter="window.entered=true" ondblclick="window.doubled=true"
                    oncontextmenu="window.right=true;return false">Target</button>
                <div id="source" draggable="true" ondragstart="window.drags++;event.dataTransfer.setData('text/plain','Ant')">Drag</div>
                <div style="padding:20px" id="drop" ondragover="event.preventDefault()"
                    ondrop="event.preventDefault();window.drops++">Drop</div>
                <script>window.drags = 0; window.drops = 0;</script>
                """);
        var input = find("//input[@disabled] | //input[@id='new']");
        input.typeText("abc");
        input.pressKey("Control+A");
        input.typeText("xyz");
        assertEquals("xyz", page.javaScript().execute("document.querySelector('#new').value"));
        assertEquals("new", input.executeScript("el => el.id"));
        assertEquals("abc", input.executeScript("(el,arg) => el.dataset.value=arg", "abc"));
        var button = find("//button[1] | //button[@id='target']");
        button.hoverElement();
        button.doubleClickElement();
        button.rightClickElement();
        assertEquals(true, page.javaScript().execute("window.entered && window.doubled && window.right"));
        find("//input[@disabled] | //div[@id='source']").dragAndDropTo(find("//button[1] | //div[@id='drop']"));
        assertEquals("1:1", page.javaScript().execute("drags + ':' + drops"));
    }

    @AntTest @AntData("data/public-page.json")
    void keyboardFillAndSelectUseEligibleTargetsWithoutPointerActions() {
        tab().playwrightPage().setContent("""
                <input id="readonly" readonly>
                <input id="preferred" style="pointer-events:none"><input id="backup">
                <select id="unavailable"><option>initial</option></select>
                <select id="preferredSelect" style="pointer-events:none">
                  <option>initial</option><option>blue</option>
                </select>
                <select id="backupSelect"><option>initial</option><option>blue</option></select>
                <script>
                  window.eventsSeen = [];
                  for (const kind of ['input', 'change', 'keydown', 'pointerdown', 'click'])
                    document.addEventListener(kind, e => eventsSeen.push(e.target.id + ':' + kind));
                </script>
                """);
        var field = find("//input[@id='readonly'] | //input[@id='preferred'] | //input[@id='backup']");
        field.inputValue("x");
        var keyboard = find("//input[@id='preferred'] | //input[@id='backup']");
        keyboard.pressKey("End");
        keyboard.typeText("y");
        tab().playwrightPage().locator("#preferred").blur();
        var select = find("//select[@id='unavailable'] | //select[@id='preferredSelect'] | //select[@id='backupSelect']");
        select.selectOptionByValue("blue");
        assertEquals("xy", tab().playwrightPage().locator("#preferred").inputValue());
        assertEquals("", tab().playwrightPage().locator("#backup").inputValue());
        assertEquals("initial", tab().playwrightPage().locator("#backupSelect").inputValue());
        assertEquals("preferred:input,preferred:keydown,preferred:keydown,preferred:input,preferred:change,"
                + "preferredSelect:input,preferredSelect:change", tab().javaScript().execute("eventsSeen.join()"));
    }

    @AntTest @AntData("data/public-page.json")
    void skipsInertCandidatesWithinTheFirstMatchingBranch() {
        var tab = tab();
        var page = tab.playwrightPage();
        page.setContent("""
                <input id="previous">
                <section inert><input class="candidate" id="inertField"></section>
                <input class="candidate" id="eligible" style="pointer-events:none">
                <input id="later">
                <script>
                  window.edits = [];
                  for (const kind of ['input', 'keydown']) {
                    document.addEventListener(kind, e => edits.push(e.target.id + ':' + kind));
                  }
                </script>
                """);
        var target = tab.element("editable", AntLocator.any("css=.candidate", "css=#later"));
        var previous = page.locator("#previous");
        var eligible = page.locator("#eligible");
        previous.focus();
        target.inputValue("x");
        assertEquals("x", eligible.inputValue());
        eligible.evaluate("el => { el.value = ''; }");
        previous.focus();
        target.typeText("y");
        previous.focus();
        target.pressEnter();

        assertEquals("", previous.inputValue());
        assertEquals("", page.locator("#inertField").inputValue());
        assertEquals("", page.locator("#later").inputValue());
        assertEquals("y", eligible.inputValue());
        assertEquals("eligible:input,eligible:keydown,eligible:input,eligible:keydown", page.evaluate("edits.join()"));
    }

    @AntTest @AntData("data/public-page.json")
    void leavesPreviouslyFocusedInputAloneWhenNoKeyboardTargetIsEligible() {
        var tab = tab();
        var page = tab.playwrightPage();
        page.setContent("""
                <input id="previous" value="unchanged">
                <div inert id="host"></div>
                <button id="disabled" disabled>Disabled</button>
                <script>
                  host.attachShadow({mode:'open'}).innerHTML = '<input id="inertField">';
                  window.keys = 0;
                  document.addEventListener('keydown', () => keys++);
                  previous.focus();
                </script>
                """);
        var key = tab.element("key", AntLocator.any("css=#inertField", "css=#disabled"));
        assertThrows(AntLocatorTimeoutException.class, key::pressEnter);
        var direct = new AntWebElement(page.locator("#inertField"));
        assertThrows(AntLocatorTimeoutException.class, () -> direct.typeText("x"));
        assertEquals("previous", page.evaluate("document.activeElement.id"));
        assertEquals("unchanged", page.locator("#previous").inputValue());
        assertEquals(0, page.evaluate("keys"));
    }

    @AntTest @AntData("data/public-page.json")
    void keyboardActionsStayInsideTheModalDialog() {
        var tab = tab();
        var page = tab.playwrightPage();
        page.setContent("""
                <input id="background">
                <div id="host"></div>
                <script>
                  const shadow = host.attachShadow({mode:'open'});
                  shadow.innerHTML = `<dialog><input id="previous" value="unchanged">
                    <input id="inside" style="pointer-events:none"></dialog>`;
                  window.edits = [];
                  for (const kind of ['input', 'keydown']) {
                    document.addEventListener(kind, e => edits.push(e.composedPath()[0].id + ':' + kind));
                  }
                  shadow.querySelector('dialog').showModal();
                  shadow.querySelector('#previous').focus();
                </script>
                """);
        var target = tab.element("editable", AntLocator.any("css=#background", "css=#inside"));
        var background = page.locator("#background");
        var previous = page.locator("#previous");
        var inside = page.locator("#inside");
        target.inputValue("x");
        assertEquals("x", inside.inputValue());
        inside.evaluate("el => { el.value = ''; }");
        previous.focus();
        target.typeText("y");
        previous.focus();
        target.pressEnter();

        var blocked = AntWebElement.deferred("background", () -> background, Duration.ofMillis(500));
        previous.focus();
        assertThrows(AntLocatorTimeoutException.class, blocked::pressEnter);
        assertThrows(AntLocatorTimeoutException.class, () -> blocked.typeText("z"));
        assertThrows(AntLocatorTimeoutException.class, () -> blocked.inputValue("z"));
        assertEquals("", background.inputValue());
        assertEquals("unchanged", previous.inputValue());
        assertEquals("y", inside.inputValue());
        assertEquals("inside:input,inside:keydown,inside:input,inside:keydown", page.evaluate("edits.join()"));
    }

    @AntTest @AntData("data/public-page.json")
    void keyboardActionsCheckTheFullEmbeddingFramePath() {
        var page = tab().playwrightPage();
        page.setContent("""
                <iframe id="outside" srcdoc="<iframe srcdoc='<input id=field>'></iframe>"></iframe>
                <dialog>
                  <input id="previous">
                  <iframe id="inside" sandbox="allow-scripts" style="pointer-events:none"
                    srcdoc="<input id='field' onkeydown='this.dataset.keys=(Number(this.dataset.keys)||0)+1'>"></iframe>
                </dialog>
                <script>
                  window.parentKeys = 0;
                  document.addEventListener('keydown', () => parentKeys++);
                  document.querySelector('dialog').showModal();
                  document.querySelector('#previous').focus();
                </script>
                """);
        var outside = page.frameLocator("#outside").frameLocator("iframe").locator("#field");
        var blocked = AntWebElement.deferred("background field", () -> outside, Duration.ofMillis(750));
        assertThrows(AntLocatorTimeoutException.class, blocked::pressEnter);
        assertThrows(AntLocatorTimeoutException.class, () -> blocked.typeText("x"));
        assertThrows(AntLocatorTimeoutException.class, () -> blocked.inputValue("x"));
        assertEquals("", outside.inputValue());
        assertEquals("", page.locator("#previous").inputValue());
        assertEquals(0, page.evaluate("parentKeys"));

        var inside = page.frameLocator("#inside").locator("#field");
        var eligible = new AntWebElement(inside);
        eligible.inputValue("x");
        assertEquals("x", inside.inputValue());
        eligible.typeText("y");
        eligible.pressEnter();
        assertTrue(inside.inputValue().contains("y"));
        assertEquals("2", inside.getAttribute("data-keys"));
        assertEquals(0, page.evaluate("parentKeys"));
    }

    @AntTest @AntData("data/public-page.json")
    void singleProbeTimeoutPreservesPriorityAndStillAllowsFallback() {
        var page = tab().playwrightPage();
        page.setContent("""
                <input type="checkbox" id="primary"><input type="checkbox" id="backup">
                <script>window.hits=[]; document.addEventListener('click', e => hits.push(e.target.id));</script>
                """);
        var primary = page.locator("#primary");
        var backup = page.locator("#backup");
        var injectTimeout = new AtomicBoolean(true);
        var timeout = Duration.ofSeconds(5);
        var target = AntWebElement.deferred("checkbox", () -> primary, timeout,
                () -> new ActionTargets(page, () -> List.of(failFirstProbe(primary, injectTimeout), backup), timeout));
        target.checkElement();
        assertFalse(injectTimeout.get());
        assertEquals("primary", page.evaluate("hits.join()"));
        assertTrue(primary.isChecked());
        assertFalse(backup.isChecked());

        primary.evaluate("el => { el.checked = false; el.style.pointerEvents = 'none'; }");
        injectTimeout.set(true);
        target.checkElement();
        assertFalse(injectTimeout.get());
        assertEquals("primary,backup", page.evaluate("hits.join()"));
        assertFalse(primary.isChecked());
        assertTrue(backup.isChecked());

        primary.evaluate("el => { el.style.pointerEvents = ''; }");
        var readyAfterSlice = new AtomicBoolean(false);
        var realTargets = new ActionTargets(page, () -> List.of(primary, backup), timeout);
        var chosen = AntActionEngine.resolve(realTargets, "checkbox", "checkElement", timeout.toMillis(), (locator, millis) -> {
            if (readyAfterSlice.compareAndSet(false, true)) {
                simulateOverrun(Duration.ofMillis((long) millis + 10));
                return false;
            }
            return ActionTargets.clickable(locator, millis);
        });
        chosen.locator().check(new Locator.CheckOptions().setTimeout(chosen.millis()));
        assertEquals("primary,backup,primary", page.evaluate("hits.join()"));
    }

    private static Locator failFirstProbe(Locator locator, AtomicBoolean pending) {
        return (Locator) Proxy.newProxyInstance(Locator.class.getClassLoader(), new Class<?>[]{Locator.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("evaluate") && pending.compareAndSet(true, false)) {
                        throw new TimeoutError("Synthetic selector timeout before dispatch");
                    }
                    try {
                        Object result = method.invoke(locator, arguments);
                        return result instanceof Locator derived ? failFirstProbe(derived, pending) : result;
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
    }

    @AntTest @AntData("data/public-page.json")
    void stopsBeforeProbingWhenLookupExceedsTheOperationDeadline() {
        var page = tab().playwrightPage();
        var original = page.locator("button");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var delayed = (Locator) Proxy.newProxyInstance(Locator.class.getClassLoader(), new Class<?>[]{Locator.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("filter")) return proxy;
                    if (method.getName().equals("count")) {
                        // Simulate a driver call that returns after its caller's deadline.
                        simulateOverrun(Duration.ofMillis(300));
                        calls.incrementAndGet();
                        return 1;
                    }
                    return method.invoke(original, arguments);
                });
        var timeout = Duration.ofMillis(200);
        var targets = new ActionTargets(page, () -> List.of(delayed, original), timeout);
        var failure = assertThrows(AntLocatorTimeoutException.class, () -> AntActionEngine.resolve(
                targets, "synthetic action", "clickElement", timeout.toMillis(),
                (locator, millis) -> fail("No probe should start after the lookup deadline")));
        assertEquals(1, calls.get());
        assertTrue(failure.getMessage().contains("#1 LOOKUP_DEADLINE"));
        assertTrue(failure.getMessage().contains("phase=lookup"));
        assertTrue(failure.getMessage().contains("remainingMs=0"));
    }

    private static void simulateOverrun(Duration duration) {
        long end = System.nanoTime() + duration.toNanos();
        long remaining;
        while ((remaining = end - System.nanoTime()) > 0) java.util.concurrent.locks.LockSupport.parkNanos(remaining);
    }

    @AntTest @AntData("data/public-page.json")
    void failedCheckboxPostconditionDoesNotReplayTheClick() {
        tab().playwrightPage().setContent("""
                <input id="primary" type="checkbox" onclick="window.hits.push(this.id); event.preventDefault()">
                <input id="backup" type="checkbox" onclick="window.hits.push(this.id)">
                <script>window.hits = [];</script>
                """);
        var check = find("//input[@id='primary'] | //input[@id='backup']");
        assertThrows(com.microsoft.playwright.PlaywrightException.class, check::checkElement);
        assertEquals("primary", tab().javaScript().execute("hits.join()"));
        assertFalse(tab().playwrightPage().locator("#backup").isChecked());
    }
}
