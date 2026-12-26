package ant.web;

import ant.data.AntData;
import ant.junit.AntTest;
import ant.test.AntWebTest;
import ant.wait.AntWait;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.TimeoutError;
import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;

class ClickProbeTest extends AntWebTest {
    @AntTest @AntData("data/public-page.json")
    void waitsNearDeadlineAndLocatorFallbackSubmitOnlyOnDispatch() throws Exception {
        var submissions = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                byte[] html = """
                        <!doctype html>
                        <button id="primary">Confirm</button>
                        <button id="backup">Confirm</button>
                        <div id="cover" style="position:absolute; inset:0 auto auto 0; width:78px;
                             height:40px; background:white"></div>
                        <script>
                          window.pending = [];
                          window.interactions = [];
                          for (const kind of ['pointerdown', 'pointerup', 'click'])
                            document.addEventListener(kind, e => interactions.push(e.target.id + ':' + kind));
                          const submit = () => pending.push(fetch('/confirm', {method:'POST'}));
                          primary.onclick = submit;
                          backup.onclick = submit;
                        </script>
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
                exchange.sendResponseHeaders(200, html.length);
                exchange.getResponseBody().write(html);
            }
        });
        server.createContext("/confirm", exchange -> {
            try (exchange) {
                if ("POST".equals(exchange.getRequestMethod())) submissions.incrementAndGet();
                exchange.sendResponseHeaders(204, -1);
            }
        });
        server.createContext("/count", exchange -> {
            try (exchange) {
                byte[] count = Integer.toString(submissions.get()).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, count.length);
                exchange.getResponseBody().write(count);
            }
        });
        server.start();
        try {
            var tab = web().context().page();
            var page = tab.playwrightPage();
            tab.open("http://127.0.0.1:" + server.getAddress().getPort());
            var blocked = tab.element("primary", AntLocator.any("css=#primary", "css=#missing"));
            Assertions.assertFalse(AntWait.toBeClickable(blocked, Duration.ofMillis(300)));
            var confirm = tab.element("confirm", AntLocator.any("css=#primary", "css=#backup"));
            Assertions.assertTrue(AntWait.toBeClickable(confirm));
            var direct = new AntWebElement(page.locator("#backup"));
            var reachable = tab.element("reachable", AntLocator.any("css=#missing", "css=#backup"));
            int ready = 0;
            int[] budgets = {112, 124, 132, 140, 148, 156, 164, 176, 192, 204, 220, 232,
                    260, 280, 300, 320, 340, 360, 380, 400, 420, 440, 480, 520};
            for (int millis : budgets) {
                var timeout = Duration.ofMillis(millis);
                AntWait.toBeClickable(direct, timeout);
                if (AntWait.toBeClickable(reachable, timeout)) ready++;
            }
            Assertions.assertTrue(ready > 0, "reachable button never selected");
            page.evaluate("async () => { await new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r)));"
                    + " await Promise.all(pending); }");
            Assertions.assertEquals("", page.evaluate("interactions.join()"));
            Assertions.assertEquals("0", page.evaluate("async () => (await fetch('/count')).text()"));
            Assertions.assertEquals(204, tab.network().waitForResponse("POST", "/confirm", confirm::clickElement).status());
            Assertions.assertEquals("1", page.evaluate("async () => (await fetch('/count')).text()"));
            Assertions.assertEquals("backup:pointerdown,backup:pointerup,backup:click", page.evaluate("interactions.join()"));

            page.locator("#cover").evaluate("el => setTimeout(() => el.remove(), 250)");
            Assertions.assertTrue(AntWait.toBeClickable(blocked));
            Assertions.assertEquals("1", page.evaluate("async () => (await fetch('/count')).text()"));

            var primary = page.locator("#primary");
            var dispatches = new AtomicInteger();
            var uncertain = (Locator) Proxy.newProxyInstance(Locator.class.getClassLoader(), new Class<?>[]{Locator.class},
                    (proxy, method, args) -> {
                        try {
                            Object result = method.invoke(primary, args);
                            if (method.getName().equals("click")) {
                                dispatches.incrementAndGet();
                                throw new TimeoutError("Synthetic driver timeout after click");
                            }
                            return result;
                        } catch (InvocationTargetException error) {
                            throw error.getCause();
                        }
                    });
            var events = new java.util.ArrayList<ant.event.AntEvent>();
            try (var registration = ant.core.AntCore.events().subscribe(events::add)) {
                Assertions.assertThrows(TimeoutError.class, new AntWebElement(uncertain)::clickElement);
            }
            page.evaluate("async () => await Promise.all(pending)");
            Assertions.assertEquals("2", page.evaluate("async () => (await fetch('/count')).text()"));
            Assertions.assertEquals(1, dispatches.get());
            Assertions.assertTrue(events.stream().anyMatch(event -> event.target().contains("phase=dispatch")
                    && event.target().contains("outcome=uncertain")));
        } finally {
            server.stop(0);
        }
    }

    @AntTest @AntData("data/public-page.json")
    void handlesOffscreenShadowTargetsAndOccludedFrames() {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("""
                <iframe id="frame" sandbox="allow-scripts" style="width:180px;height:100px"
                  srcdoc="<button onclick='this.textContent=&quot;Done&quot;'>Frame</button>"></iframe>
                <div id="cover" style="position:absolute;top:0;left:0;width:200px;height:115px;background:white"></div>
                <div style="height:1500px"></div>
                <div id="host"></div>
                <script>
                  host.attachShadow({mode:'open'}).innerHTML = '<button id="shadow">Offscreen</button>';
                  host.shadowRoot.firstChild.onclick = e => e.target.textContent = 'Done';
                </script>
                """);
        var inFrame = tab.frame("#frame").element("frame button", AntBy.css("button"));
        Assertions.assertFalse(AntWait.toBeClickable(inFrame, Duration.ofMillis(400)));
        page.locator("#cover").evaluate("el => el.remove()");
        inFrame.clickElement();
        Assertions.assertEquals("Done", inFrame.getText());

        var shadow = tab.element("shadow button", AntLocator.any("css=#missing", "css=#shadow"));
        Assertions.assertTrue(AntWait.toBeClickable(shadow));
        Assertions.assertEquals("Offscreen", shadow.getText());
        shadow.clickElement();
        Assertions.assertEquals("Done", shadow.getText());
    }

    @AntTest @AntData("data/public-page.json")
    void scrollsAnOffscreenFrameWithoutUsingThePageClockOrDispatching() {
        var tab = web().context().page();
        var page = tab.playwrightPage();
        page.setContent("""
                <div style="height:220vh"></div>
                <iframe id="frame" srcdoc="<button onclick='this.textContent=Number(this.textContent)+1'>0</button>
                  <script>const now=Date.now.bind(Date); Date.now=()=>now()+3600000;</script>"></iframe>
                """);
        var button = tab.frame("#frame").element("frame button", AntBy.css("button"));
        Assertions.assertTrue(AntWait.toBeClickable(button, Duration.ofMillis(1800)));
        Assertions.assertEquals("0", button.getText());
        button.clickElement();
        Assertions.assertEquals("1", button.getText());
    }
}
