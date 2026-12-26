# AntWait and AntAssert

This Java 21 library uses Playwright to wait for web conditions. Pass an `AntWebElement` directly to `AntWait`. Each call waits up to five seconds by default and accepts a `Duration` override.

## Use an AntWebElement in an if statement

```java
import ant.wait.AntWait;
import ant.web.AntWebElement;
import java.time.Duration;

AntWebElement loginButton = new AntWebElement(page.getByTestId("sign-in"));
AntWebElement dashboard = new AntWebElement(page.getByTestId("dashboard"));

if (AntWait.toBeInvisible(loginButton)) {
    dashboard.shouldBeVisible();
}

if (AntWait.toBeVisible(loginButton, Duration.ofSeconds(2))) {
    loginButton.clickElement();
}
```

Element waits return `true` when the condition is met and `false` when it times out. `toBeInvisible(element)` accepts an element that is hidden or has left the DOM. Errors such as a locator matching multiple elements or a closed tab still propagate. For a required condition, use `assertTrue(AntWait.toBeInvisible(loginButton))`. [Playwright `Locator.waitFor`](https://playwright.dev/java/docs/api/class-locator#locator-wait-for)

## Wait for conditions, scroll, and capture events

```java
AntWebElement submit = new AntWebElement(page.getByTestId("submit"));

if (AntWait.scrollIntoView(submit) && AntWait.toBeClickable(submit)) {
    AntWait.forPage(page).forResponse(
            response -> response.url().endsWith("/api/orders") && response.status() == 201,
            submit::clickElement);
}
```

| Goal | Methods |
|---|---|
| Attached, detached, visible, or invisible | `toBeAttached(element)`, `toBeDetached(element)`, `toBeVisible(element)`, `toBeInvisible(element)` |
| Interaction state | `toBeEnabled(element)`, `toBeDisabled(element)`, `toBeEditable(element)`, `toBeNonEditable(element)`, `toBeChecked(element)`, `toBeUnchecked(element)`, `toBeClickable(element)` |
| Content and count | `toHaveText(element, text)`, `toContainText(element, text)`, `toHaveValue(element, value)`, `toHaveAttribute(element, name, value)`, `toHaveClass(element, className)`, `toHaveCssProperty(element, property, value)`, `toHaveCount(element, count)` |
| Viewport and element scrolling | `toBeInViewport(element)`, `toBeInViewport(element, 0.5)`, `toBeOutsideViewport(element)`, `scrollIntoView(element)`, `scrollBy(element, x, y)` |
| Page scrolling through `forPage(page)` | `scrollBy(x, y)`, `scrollTo(x, y)`, `scrollToBottom()` |
| Navigation and conditions through `forPage(page)` | `toHaveUrl(...)`, `toHaveTitle(...)`, `toReachLoadState(...)`, `untilJavaScript(...)` |
| Events through `forPage(page)` | `forRequest(predicate, trigger)`, `forResponse(predicate, trigger)`, `forPopup(trigger)`, `forDownload(trigger)`, `forFileChooser(trigger)` |

`toBeDetached(element)` confirms the element has left the DOM. `toBeClickable(element)` checks DOM state and whether the click point receives pointer events. Ant may scroll the element and its enclosing iframes into view during that check. [Playwright Java Assertions](https://playwright.dev/java/docs/api/class-locatorassertions) · [Playwright Auto-waiting](https://playwright.dev/java/docs/actionability)

Locator diagnostics report lookup time (`lookupMs`), readiness check time (`readinessMs`), and the remaining budget (`remainingMs`). Playwright Java can return a locator count after the deadline because `Locator.count()` accepts no timeout. Ant records `LOOKUP_DEADLINE` and stops before the next probe or action. A timeout during an action records `phase=dispatch` and `outcome=uncertain`. `forResponse` records the wait budget and total time, including the trigger callback.

Both element scrolling methods return `true` when Playwright performs the action and `false` on timeout. To check the position afterward, use `AntWait.scrollIntoView(element) && AntWait.toBeInViewport(element)`. Pass an iframe locator to the `AntWebElement` constructor to use the same API inside a frame. [Playwright Java Locator](https://playwright.dev/java/docs/api/class-locator)

Event waits register before calling `trigger`. This captures responses, popups, or downloads that appear immediately after the action. [Playwright Java Events](https://playwright.dev/java/docs/events)

## Require a condition with AntAssert

```java
import ant.assertions.AntAssert;

AntAssert.verifyPresent(loginButton);
AntAssert.verifyVisible(loginButton, Duration.ofSeconds(3));
AntAssert.verifyValue(emailInput, "demo@example.test");
loginButton.clickElement();
AntAssert.verifyInvisible(loginButton);
AntAssert.verifyText(statusLabel, "Signed in");
AntAssert.verifyTrue(sessionCreated, "Ứng dụng đã tạo phiên đăng nhập");
AntAssert.verifyEquals(200, statusCode, "Mã phản hồi đăng nhập");
```

The `verify...` methods fail the test as soon as the check fails. Web assertions wait five seconds by default and accept a `Duration` override. Errors include the check name, locator, timeout, and any expected and actual values. `verifyPresent(element)` checks whether an element is in the DOM, even if hidden. `verifyNotPresent(element)` waits until no DOM element matches the locator.

| Goal | Methods |
|---|---|
| DOM presence and visibility | `verifyPresent`, `verifyNotPresent`, `verifyVisible`, `verifyInvisible` |
| Control state | `verifyEnabled`, `verifyDisabled`, `verifyChecked`, `verifyUnchecked`, `verifyClickable` |
| Web content | `verifyText` (`String` or `Pattern`), `verifyTextContains`, `verifyValue`, `verifyAttribute`, `verifyCount` |
| Java values | `verifyTrue`, `verifyFalse`, `verifyEquals`, `verifyNotEquals`, `verifyNull`, `verifyNotNull` |

Java assertions accept an optional trailing `String message`. `verifyEquals` takes `expected` before `actual`. `AntWebElement.shouldBeVisible()` and `shouldHaveText(...)` use the same checks as `AntAssert`.

## Build and test

From the workspace root, install Chromium for Playwright, then run the browser tests and package the JAR.

```powershell
mvn -f ant-core/pom.xml install
mvn -f ant-wait/pom.xml exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.args=install chromium"
mvn -f ant-reactor.xml -pl ant-wait -am package
```

Maven creates `ant-wait/target/ant-framework-wait-1.0.0.jar`. To use it from another Maven project on the same machine, run `mvn -f ant-reactor.xml -pl ant-wait -am install`, then declare the dependency `ant:ant-framework-wait:1.0.0`.

Create an `AntWebElement` from a `Locator` or let `@AntWebTest` bind a field annotated with `@WebElement`. Automatically bound elements use `ant.assertionTimeoutMs` as their default timeout. `AntPage.waitUntil()` uses the same timeout for page conditions. [Ant Web guide](../ant-web/README.md)
