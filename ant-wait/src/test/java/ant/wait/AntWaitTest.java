package ant.wait;

import ant.assertions.AntAssert;
import ant.web.AntWebElement;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Download;
import com.microsoft.playwright.FileChooser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.LoadState;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.opentest4j.AssertionFailedError;

import java.time.Duration;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AntWaitTest {
    private static final String APP_URL = "https://wait.test";
    private Playwright playwright;
    private Browser browser;
    private BrowserContext context;
    private Page page;

    @Test
    void respectsInterruptionBeforeInvokingCustomCondition() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(IllegalStateException.class, () -> AntWait.until(() -> true));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void lateResultDoesNotExtendTheDeadline() {
        var gate = new java.util.concurrent.CountDownLatch(1);
        assertFalse(AntWait.until(() -> {
            try {
                return !gate.await(40, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
        }, Duration.ofMillis(10)));
    }

    @BeforeAll
    void startBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch();
    }

    @AfterAll
    void stopBrowser() {
        try {
            if (browser != null) {
                browser.close();
            }
        } finally {
            if (playwright != null) {
                playwright.close();
            }
        }
    }

    @BeforeEach
    void createPage() {
        context = browser.newContext(new Browser.NewContextOptions()
                .setViewportSize(800, 500)
                .setAcceptDownloads(true));
        page = context.newPage();
    }

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void distinguishesHiddenFromDetachedAndFollowsAReplacement() {
        page.setContent("<button id='save' hidden>Save</button>");
        AntWebElement save = new AntWebElement(page.locator("#save"));

        assertTrue(AntWait.toBeAttached(save));
        assertTrue(AntWait.toBeInvisible(save));

        page.evaluate("() => { setTimeout(() => { document.querySelector('#save').hidden = false; }, 80); }");
        assertTrue(AntWait.toBeVisible(save));

        page.evaluate("""
                () => {
                    setTimeout(() => {
                        const oldButton = document.querySelector('#save');
                        const newButton = oldButton.cloneNode();
                        newButton.textContent = 'Saved';
                        oldButton.replaceWith(newButton);
                    }, 80);
                }
                """);
        assertTrue(AntWait.toHaveText(save, Pattern.compile("^Saved$")));

        page.evaluate("() => { setTimeout(() => { document.querySelector('#save').hidden = true; }, 80); }");
        assertTrue(AntWait.toBeInvisible(save));
        assertTrue(AntWait.toBeAttached(save));

        page.evaluate("() => { setTimeout(() => document.querySelector('#save').remove(), 80); }");
        assertTrue(AntWait.toBeDetached(save));
        assertTrue(AntWait.toBeInvisible(save));
    }

    @Test
    void returnsVisibilityAsBooleanForAnAntWebElement() {
        page.setContent("<button id='login'>Sign in</button>");
        AntWebElement loginButton = new AntWebElement(page.locator("#login"));
        Duration shortTimeout = Duration.ofMillis(150);

        assertTrue(AntWait.toBeVisible(loginButton));
        assertFalse(AntWait.toBeInvisible(loginButton, shortTimeout));

        page.evaluate("() => { setTimeout(() => { document.querySelector('#login').hidden = true; }, 80); }");
        assertTrue(AntWait.toBeInvisible(loginButton));
        assertFalse(AntWait.toBeVisible(loginButton, shortTimeout));

        page.evaluate("() => { setTimeout(() => { document.querySelector('#login').hidden = false; }, 80); }");
        assertTrue(AntWait.toBeVisible(loginButton));
        page.locator("#login").evaluate("element => element.remove()");
        assertTrue(AntWait.toBeInvisible(loginButton));
    }

    @Test
    void keepsLocatorAndBrowserErrorsVisibleToTheCaller() {
        page.setContent("<button>Sign in</button><button>Sign in</button>");
        AntWebElement duplicateButtons = new AntWebElement(page.getByText("Sign in"));

        var strictError = assertThrows(PlaywrightException.class, () -> AntWait.toBeVisible(duplicateButtons));
        assertTrue(strictError.getMessage().contains("strict mode violation"));
        var strictAssertionError = assertThrows(AssertionFailedError.class,
                () -> AntWait.toHaveText(duplicateButtons, "Sign in"));
        assertTrue(strictAssertionError.getMessage().contains("strict mode violation"));
        assertThrows(IllegalArgumentException.class,
                () -> AntWait.toBeInvisible(duplicateButtons, Duration.ZERO));

        AntWebElement button = new AntWebElement(page.getByText("Sign in").first());
        page.close();
        assertThrows(PlaywrightException.class, () -> AntWait.toBeInvisible(button));
        assertThrows(PlaywrightException.class, () -> AntWait.toHaveText(button, "Sign in"));
    }

    @Test
    void antWebElementUsesTheSameLocatorForActionsAndStaticWaits() {
        page.setContent("""
                <input id="email">
                <select id="workspace"><option value="default">Default</option><option value="team">Team</option></select>
                <button id="submit" onclick="this.textContent = 'Saved'">Save</button>
                """);
        AntWebElement email = new AntWebElement(page.locator("#email"));
        AntWebElement workspace = new AntWebElement(page.locator("#workspace"));
        AntWebElement submit = new AntWebElement(page.locator("#submit"));

        email.inputValue("demo@example.test");
        assertEquals("demo@example.test", email.getInputValue());
        workspace.selectOptionByValue("team");
        assertTrue(AntWait.toHaveValue(workspace, "team"));
        submit.shouldBeVisible();
        submit.clickElement();
        submit.shouldHaveText("Saved");
    }

    @Test
    void assertsPresenceVisibilityAndRemovalSeparately() {
        page.setContent("<button id='login' hidden>Sign in</button>");
        AntWebElement loginButton = new AntWebElement(page.locator("#login"));

        AntAssert.verifyPresent(loginButton);
        AntAssert.verifyInvisible(loginButton);
        AssertionFailedError failure = assertThrows(AssertionFailedError.class,
                () -> AntAssert.verifyVisible(loginButton, Duration.ofMillis(150)));
        assertTrue(failure.getMessage().contains("verifyVisible"));
        assertTrue(failure.getMessage().contains("#login"));
        assertTrue(failure.getMessage().contains("150 ms"));
        assertInstanceOf(TimeoutError.class, failure.getCause());

        page.evaluate("() => { setTimeout(() => { document.querySelector('#login').hidden = false; }, 80); }");
        AntAssert.verifyVisible(loginButton);
        page.evaluate("() => { setTimeout(() => document.querySelector('#login').remove(), 80); }");
        AntAssert.verifyNotPresent(loginButton);
        AntAssert.verifyInvisible(loginButton);
    }

    @Test
    void assertsDelayedTextAndRetainsLastObservedValueOnFailure() {
        page.setContent("<p id='status'>Pending</p>");
        AntWebElement status = new AntWebElement(page.locator("#status"));

        page.evaluate("() => { setTimeout(() => { document.querySelector('#status').textContent = 'Order ready'; }, 80); }");
        AntAssert.verifyText(status, Pattern.compile("^Order ready$"));
        AntAssert.verifyTextContains(status, "ready");
        AssertionFailedError failure = assertThrows(AssertionFailedError.class,
                () -> AntAssert.verifyText(status, "Order sent", Duration.ofMillis(150)));

        assertEquals("Order sent", failure.getExpected().getValue());
        assertEquals("Order ready", failure.getActual().getValue());
        assertTrue(failure.getMessage().contains("#status"));
        assertTrue(failure.getMessage().contains("150 ms"));
        assertInstanceOf(AssertionFailedError.class, failure.getCause());
    }

    @Test
    void assertsControlStatesValuesAttributesAndCount() {
        page.setContent("""
                <input id="email" disabled value="demo@example.test">
                <input id="remember" type="checkbox" checked>
                <button id="submit" onclick="this.textContent = 'Clicked'">Sign in</button>
                """);
        AntWebElement email = new AntWebElement(page.locator("#email"));
        AntWebElement remember = new AntWebElement(page.locator("#remember"));
        AntWebElement submit = new AntWebElement(page.locator("#submit"));

        AntAssert.verifyDisabled(email);
        AntAssert.verifyValue(email, "demo@example.test");
        AntAssert.verifyAttribute(remember, "type", "checkbox");
        AntAssert.verifyChecked(remember);
        AntAssert.verifyCount(new AntWebElement(page.locator("input")), 2);
        AntAssert.verifyClickable(submit);
        AntAssert.verifyText(submit, "Sign in");

        page.locator("#email").evaluate("element => { element.disabled = false; }");
        page.locator("#remember").uncheck();
        AntAssert.verifyEnabled(email);
        AntAssert.verifyUnchecked(remember);
    }

    @Test
    void preservesOperationalFailuresInAntAssert() {
        page.setContent("<button>Sign in</button><button>Sign in</button>");
        AntWebElement duplicateButtons = new AntWebElement(page.getByText("Sign in"));

        var strictError = assertThrows(PlaywrightException.class, () -> AntAssert.verifyPresent(duplicateButtons));
        assertTrue(strictError.getMessage().contains("strict mode violation"));
        var strictTextError = assertThrows(AssertionFailedError.class,
                () -> AntAssert.verifyText(duplicateButtons, "Sign in"));
        assertTrue(strictTextError.getMessage().contains("strict mode violation"));
        assertThrows(IllegalArgumentException.class, () -> AntAssert.verifyVisible(duplicateButtons, Duration.ZERO));

        page.close();
        assertThrows(PlaywrightException.class, () -> AntAssert.verifyInvisible(duplicateButtons));
    }

    @Test
    void waitsForControlStateAndChecksClickabilityWithoutClicking() {
        page.setContent("""
                <input id="email" disabled value="before@example.test">
                <input id="remember" type="checkbox">
                <button id="submit" disabled onclick="this.textContent = 'Clicked'">Submit</button>
                """);
        AntWebElement email = new AntWebElement(page.locator("#email"));
        AntWebElement remember = new AntWebElement(page.locator("#remember"));
        AntWebElement submit = new AntWebElement(page.locator("#submit"));

        assertTrue(AntWait.toBeDisabled(email));
        assertTrue(AntWait.toBeNonEditable(email));
        assertTrue(AntWait.toBeUnchecked(remember));
        assertFalse(AntWait.toBeClickable(submit, Duration.ofMillis(150)));

        page.evaluate("""
                () => {
                    setTimeout(() => {
                        document.querySelector('#email').disabled = false;
                        document.querySelector('#email').value = 'ready@example.test';
                        document.querySelector('#remember').checked = true;
                        document.querySelector('#submit').disabled = false;
                    }, 80);
                }
                """);

        assertTrue(AntWait.toBeEnabled(email));
        assertTrue(AntWait.toBeEditable(email));
        assertTrue(AntWait.toHaveValue(email, "ready@example.test"));
        assertTrue(AntWait.toHaveValue(email, Pattern.compile("@example\\.test$")));
        assertTrue(AntWait.toBeChecked(remember));
        assertTrue(AntWait.toBeClickable(submit));
        assertTrue(AntWait.toHaveText(submit, "Submit"));
        assertFalse(AntWait.toHaveText(submit, "Clicked", Duration.ofMillis(150)));
    }

    @Test
    void waitsForContentAttributesStylesAndCollectionSize() {
        page.setContent("<ul id='results'><li>First result</li></ul>");
        AntWebElement results = new AntWebElement(page.locator("#results"));
        AntWebElement items = new AntWebElement(page.locator("#results li"));

        page.evaluate("""
                () => {
                    setTimeout(() => {
                        const list = document.querySelector('#results');
                        list.dataset.state = 'ready';
                        list.className = 'loaded';
                        list.style.color = 'rgb(0, 128, 0)';
                        const item = document.createElement('li');
                        item.textContent = 'Second result';
                        list.append(item);
                    }, 80);
                }
                """);

        assertTrue(AntWait.toHaveCount(items, 2));
        assertTrue(AntWait.toHaveAttribute(results, "data-state", "ready"));
        assertTrue(AntWait.toHaveAttribute(results, "data-state", Pattern.compile("^rea")));
        assertTrue(AntWait.toHaveClass(results, "loaded"));
        assertTrue(AntWait.toHaveCssProperty(results, "color", "rgb(0, 128, 0)"));
        assertTrue(AntWait.toContainText(results, "Second result"));
    }

    @Test
    void scrollsThePageAndNestedContainer() {
        page.setContent("""
                <div id="panel" style="height: 100px; overflow: auto">
                    <div style="height: 350px"></div>
                    <div id="inside">Inside scroll panel</div>
                </div>
                <div style="height: 1400px"></div>
                <footer id="footer">Bottom</footer>
                """);
        AntPageWait window = AntWait.forPage(page);
        AntWebElement panel = new AntWebElement(page.locator("#panel"));
        AntWebElement inside = new AntWebElement(page.locator("#inside"));
        AntWebElement footer = new AntWebElement(page.locator("#footer"));

        assertTrue(AntWait.toBeOutsideViewport(inside));
        assertTrue(AntWait.scrollBy(panel, 0, 400));
        assertTrue(AntWait.toBeInViewport(inside, 1));

        assertTrue(AntWait.toBeOutsideViewport(footer));
        assertTrue(AntWait.scrollIntoView(footer));
        assertTrue(AntWait.toBeInViewport(footer));
        window.scrollTo(0, 0).untilJavaScript("() => window.scrollY === 0");
        window.scrollBy(0, 300).untilJavaScript("() => window.scrollY >= 300");
        window.scrollToBottom();
        assertTrue(AntWait.toBeInViewport(footer, 1));
    }

    @Test
    void waitsForPageNavigationAndBrowserConditions() {
        page.route(APP_URL + "/**", route -> route.fulfill(new Route.FulfillOptions()
                .setContentType("text/html")
                .setBody("<title>Loading</title>")));
        page.navigate(APP_URL + "/start");
        AntPageWait wait = AntWait.forPage(page);

        wait.toReachLoadState(LoadState.DOMCONTENTLOADED);
        wait.toHaveUrl(APP_URL + "/start");
        wait.toHaveTitle("Loading");
        page.evaluate("""
                () => {
                    setTimeout(() => {
                        history.pushState(null, '', '/ready');
                        document.title = 'Ready';
                        document.documentElement.dataset.state = 'ready';
                    }, 80);
                }
                """);

        wait.toHaveUrl(Pattern.compile("/ready$"));
        wait.toHaveTitle(Pattern.compile("^Ready$"));
        wait.untilJavaScript("state => document.documentElement.dataset.state === state", "ready");
    }

    @Test
    void listensForNetworkEventsBeforeTheTrigger() {
        page.route(APP_URL + "/**", route -> {
            if (route.request().url().startsWith(APP_URL + "/api/")) {
                route.fulfill(new Route.FulfillOptions().setStatus(204));
            } else {
                route.fulfill(new Route.FulfillOptions().setContentType("text/html")
                        .setBody("""
                                <button id="request" onclick="fetch('/api/request')">Send request</button>
                                <button id="response" onclick="fetch('/api/response')">Get response</button>
                                """));
            }
        });
        page.navigate(APP_URL + "/");
        AntPageWait wait = AntWait.forPage(page);
        AntWebElement sendRequest = new AntWebElement(page.locator("#request"));
        AntWebElement getResponse = new AntWebElement(page.locator("#response"));

        Request request = wait.forRequest(
                candidate -> candidate.url().endsWith("/api/request"), sendRequest::clickElement);
        assertEquals("GET", request.method());

        Response response = wait.forResponse(
                candidate -> candidate.url().endsWith("/api/response"), getResponse::clickElement);
        assertEquals(204, response.status());
    }

    @Test
    void waitsForAPopupDownloadAndFileChooser() {
        page.setContent("""
                <button id="open" onclick="window.open('about:blank')">Open</button>
                <a id="download" download="report.txt" href="data:text/plain,ready">Download</a>
                <input id="upload" type="file">
                """);
        AntPageWait wait = AntWait.forPage(page);

        AntWebElement openButton = new AntWebElement(page.locator("#open"));
        AntWebElement downloadLink = new AntWebElement(page.locator("#download"));
        AntWebElement uploadInput = new AntWebElement(page.locator("#upload"));

        Page popup = wait.forPopup(openButton::clickElement);
        assertNotSame(page, popup);
        popup.close();

        Download download = wait.forDownload(downloadLink::clickElement);
        assertEquals("report.txt", download.suggestedFilename());

        FileChooser chooser = wait.forFileChooser(uploadInput::clickElement);
        assertFalse(chooser.isMultiple());
    }

    @Test
    void acceptsLocatorsInsideFramesAndHonorsTimeouts() {
        page.setContent("<iframe id='details' srcdoc='<p>Frame contents</p>'></iframe>");
        AntWebElement frameContents = new AntWebElement(page.frameLocator("#details").getByText("Frame contents"));
        assertTrue(AntWait.toBeVisible(frameContents));

        AntWebElement missing = new AntWebElement(page.locator("#missing"));
        assertThrows(IllegalArgumentException.class, () -> AntWait.toBeVisible(missing, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> AntWait.toBeInViewport(missing, Double.NaN));
        assertFalse(AntWait.toBeVisible(missing, Duration.ofMillis(150)));
        assertFalse(AntWait.toHaveText(missing, "Ready", Duration.ofMillis(150)));
        assertFalse(AntWait.scrollIntoView(missing, Duration.ofMillis(150)));
        assertThrows(TimeoutError.class, () -> AntWait.forPage(page)
                .withTimeout(Duration.ofMillis(150)).untilJavaScript("() => false"));
    }
}
