# Ant Web

[Ant Framework overview](../README.md)

## Step screenshots

Set `ant.captureOnStep=true` in `ant.properties` to capture the active tab after each `@AntStep` finishes, including nested and failed steps. This is off by default. `ant.captureOnFailure` and `ant.captureOnSuccess` control only the artifacts captured at the end of a test. Existing tests and Page Objects require no changes.

```powershell
mvn -f ant-reactor.xml -pl ant-web -am test "-Dtest=AntWebUsageExampleTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-Dant.captureOnStep=true"
```

Open `ant-web/target/ant-report/index.html`, open a test case, and select **Step screenshots** (**Ảnh bước** in the report). Each session gets its own directory under `target/ant-artifacts`. Files are numbered in completion order. Login steps that create separate sessions use separate directories. With reporting disabled, JUnit still prints the path. API-only tests and sessions with no open tab skip screenshots. Ant logs capture failures as warnings and preserves the original test failure.

PNG screenshots mask `input[type=password]` and elements marked `data-ant-mask` in frames. Set `ant.traceOnFailure=false` or `ANT_TRACE_ON_FAILURE=false` to keep failure screenshots while disabling traces. By default, tracing follows `ant.captureOnFailure`. Screenshots can include other private content, and traces can include DOM or network data. Enable capture only in suitable environments and store the artifacts accordingly.

## Multiple locators

```java
@WebElement(value = {
    "xpath=.//button[@name={{PARAM1}}] | .//a[@role='button']",
    "css=[data-action='{{PARAM1}}']",
    "testId={{PARAM1}}",
    "text=Lưu"
}, within = "form")
private AntWebElement saveButton;
```

Call `saveButton.withParams("save").clickElement()`. Each entry can use XPath, CSS, test ID, text, or label. An entry with no prefix uses the annotation's locator type. The `|` separator splits XPath at the outermost level only. You can use `AntLocator.any("css=#save", "text=Lưu")` with `AntPage.element()`. Each operation reevaluates priorities. A separate getter can resolve to a different element from the preceding action. A field of type `AntWebElements` annotated with `@WebElement` returns the union of matches. Existing declarations are still valid, but `WebElement.value()` now returns `String[]` instead of `String`. Recompile projects that used the older version.

When Ant switches alternatives, LOCATOR events in the log and report include the branch position and reason, such as `#1 NOT_FOUND, #2 SELECTED`. The event omits parameterized locator text. Register an `AntListener` with `AntCore.events().subscribe(listener)` in a fixture or `@BeforeEach`. The subscription lasts for the current run.

See [MultiLocatorTest](src/test/java/ant/web/MultiLocatorTest.java) for checkboxes, radio buttons, drop-downs, data assertions, and `AntWait.until(condition, timeout, interval)`. Give HTTP or JDBC operations in a callback their own I/O timeouts. Polling cannot interrupt a callback that is already running.

The [API and combined web/API examples](../ant-api/README.md) share AntData, AntDataContext, AntStep, assertions, retry, and reporting.

Extend `ant.test.AntWebTest` to share setup and use `web()` to access the session. The base class uses `ant.junit.AntWebTest` to register the data and web extensions. Each case requires `@AntData` and gets its own `BrowserContext`. Ant binds Page Object fields to the main tab before `@BeforeEach`, injects `@WebElement` fields, and creates `@InjectComponent` fields in pages and nested components.

## 1. Set the URL in configuration

[ant.properties](../examples/src/test/resources/ant.properties) selects the environment. [environments/demo.properties](../examples/src/test/resources/environments/demo.properties) sets `ant.baseUrl=https://ant-login.test`. You can add `environments/sit.properties` and run with `-Dant.environment=sit`. If that file is missing, Ant reports an error before opening a browser.

```properties
ant.environment=demo
ant.log.level=INFO
ant.captureOnFailure=true
ant.captureOnSuccess=true
```

## 2. Create a Page Object in its own file

`LoginPage.java` belongs to `ant.example.pages`. It declares the login fields and actions, and `entryPath()` returns `/login`. Ant resolves the path under `ant.baseUrl` when the first action needs a tab. [LoginPage.java](../examples/src/test/java/ant/example/pages/LoginPage.java)

```java
public final class LoginPage extends AntWebPage {
    @Override
    protected String entryPath() {
        return "/login";
    }

    // Các field @WebElement, @InjectComponent và hàm đăng nhập nằm trong page này.
}
```

## 3. Instantiate the page in the test

Import `LoginPage` and initialize a field with `new LoginPage()` in the test class that extends `AntWebTest`. The extension discovers fixtures on the test classpath and installs them before binding the page. [AntWebUsageExampleTest.java](../examples/src/test/java/ant/example/AntWebUsageExampleTest.java)

```java
import ant.data.AntData;
import ant.data.AntMapData;
import ant.example.pages.LoginPage;
import ant.test.AntWebTest;
import org.junit.jupiter.api.Test;

class AntWebUsageExampleTest extends AntWebTest {
    private final LoginPage loginPage = new LoginPage();

    @Test
    @AntData("data/login.json")
    void userCanSignIn() {
        loginPage.inputEmail(AntMapData.mapData("#email"))
                .inputPassword(AntMapData.mapData("#password"))
                .submit()
                .expectSignedInAs(AntMapData.mapData("#email"));
    }
}
```

The test maps JSON data directly in the `inputEmail(...)` and `inputPassword(...)` calls. The page fills the form with those values. `submit()` starts waiting for the `POST /api/login` response before calling `signInButton.clickElement()`. `AntAssert` then checks HTTP status `200`, verifies the loading indicator is hidden, and checks the email in the account component.

## Automatic fixtures for web tests

Define a concrete class that implements `AntWebFixture` with a no-argument constructor, including an implicit default constructor. Ant scans the test classpath, creates fixture instances per test class, and calls `install(...)` on each case's new context before binding the page. Ant reuses discovery results during the run. [Demo fixture](../examples/src/test/java/ant/example/fixtures/DemoSiteFixture.java) · [Fixture discovery](src/main/java/ant/junit/FixtureCatalog.java)

The demo installs routes for `https://ant-login.test` on the `BrowserContext` so the main tab and new tabs share them. Demo accounts come from `demo/accounts.json`. `@AntData` still selects each case's input. `ant.properties` holds settings such as the URL, timeouts, and screenshot flags.

## Network, downloads, uploads, keyboard, mouse, JavaScript, and storage

Use `page()` from a Page Object to get the `AntPage`. In a test extending `AntWebTest`, use `web().context().page()`. [WebActionsTest](src/test/java/ant/web/WebActionsTest.java) covers these examples across three browsers.

```java
var network = page().network();
var login = network.waitForResponse("POST", "/api/login", signInButton::clickElement);
AntAssert.verifyEquals(200, login.status());

try (var mock = network.mockJson("**/api/items*", 200, "[]")) {
    var request = network.waitForRequest("GET", "/api/items", refresh::clickElement);
    AntAssert.verifyEquals("GET", request.method());
}
```

Waits register before running the trigger. Path strings match exactly and ignore query strings. `waitForResponse` also accepts a predicate. `route`, `mockJson`, `block`, `onRequest`, and `onResponse` return registrations that you can close with try-with-resources. These registrations apply to the current tab. Keep tokens and bodies containing personal data out of logs, screenshots, and reports.

```java
Path file = page().download(exportButton)
        .verifyFileName("report.xlsx").verifyNotEmpty()
        .saveTo(Path.of("target", "downloads", AntUtils.uuid()));
uploadInput.uploadFile(file);
uploadInput.uploadFiles(file, anotherFile);
uploadInput.clearFiles();
page().upload().chooseFiles(openChooser::clickElement, file);
```

Save the file before closing the context. `saveAs(path)` sets a new name. `saveTo(folder)` keeps the name suggested by the browser. Ant fails if the destination already exists. When a hidden input sits behind a visible button, use `chooseFiles` to click the button and wait for the file chooser.

```java
email.typeText(AntMapData.mapData("#account.email"));
email.pressKey("Control+A");
email.pressTab();
menu.hoverElement();
item.doubleClickElement();
item.rightClickElement();
source.dragAndDropTo(destination);
Object text = item.executeScript("el => el.textContent");
Object title = page().javaScript().execute("document.title");
page().keyboard().pressKey("Escape");
page().keyboard().typeText("Ant");
page().mouse().moveTo(120, 80);
page().mouse().wheel(0, 500);
```

Actions that take an AntWebElement check XPath alternatives from left to right within one timeout. Typing requires an editable field. Keyboard shortcuts require a focusable element. Right-click and double-click require clickability. Ant checks the element's position and pointer hit target for clicks, hovering, and both ends of a drag. Readiness checks can scroll elements into view before dispatching a mouse action. Direct uploads select a file input that accepts the requested file count. Clearing selects an input that already contains files. JavaScript uses a visible, enabled, stable element and executes the script once. Pass data as the second argument to `execute` or `executeScript`. Page-level, coordinate-based, and focused-key actions do not resolve XPath alternatives.

```java
var storage = page().storage();
storage.local().set("language", "vi");
storage.session().set("step", "2");
AntAssert.verifyEquals("vi", storage.local().get("language"));
storage.session().remove("step");
storage.setCookie("theme", "light");
storage.getCookie("theme");
storage.removeCookie("theme");
```

Open a URL before using storage. `local().clear()` and `session().clear()` apply to the current origin. `cookies()` reads cookies for the current URL. `clearCookies()` clears cookies for the whole browser context.

## Select data rows and map columns

This example uses [orders.csv](../examples/src/test/resources/data/orders.csv) in a class extending `ant.test.AntWebTest`.

```java
@ant.junit.AntTest
@ant.data.AntData(value = "data/orders.csv", cases = "south",
        mapping = {"Case=caseName", "City=city"}, seed = 42)
void verifyOrder() {
    org.junit.jupiter.api.Assertions.assertEquals("0012", ant.data.AntMapData.mapData("#code"));
    org.junit.jupiter.api.Assertions.assertEquals(2, ant.data.AntMapData.node("#qty").intValue());
}
```

Paths are relative to the classpath root. `mapping` renames top-level fields with `sourceColumn=newName` pairs before selecting rows. Other columns retain their names. Ant rejects blank or duplicate column names, missing source columns, and collisions after renaming. Names are case-sensitive.

Omit `cases` to run every row with `@AntTest`. Use `cases = {"north", "south"}` to select by the `caseName` string before generating data. Each selected name must match exactly one row. Source order and row numbers are retained, starting at 1 after the header. `@Test` requires exactly one row and always needs explicit case selection for a JSON array.

| Source | Types and empty cells |
| --- | --- |
| JSON, YAML (`.yaml`, `.yml`) | Use one object or a non-empty array of objects. Use `null` for a null value, `""` for an empty string, and `"0012"` for a code with leading zeros. YAML explicit tags and aliases are unsupported. |
| UTF-8 CSV | The first row contains headers. Quoted fields can contain commas, double quotes, and line breaks. After unquoting, Ant recognizes JSON numbers, `true`, `false`, and `null`. An empty cell is an empty string. `0012` stays a string. |
| XLSX | Ant reads the first sheet and uses text headers from the first row. Missing and blank cells become null. Empty string cells remain strings. Numbers and booleans retain their underlying value, including Excel date serials. Store codes such as `0012` as Text. Formula and error cells in the read range are rejected. |

`AntMapData.node` preserves the data type. `mapData` returns strings for text, numeric, and boolean values. Use `node("#missing").isNull()` to check an explicit null value. A missing field raises an error.

## AntData Dynamic

Set `seed` to reproduce random values when the file, path, row number, and browser remain the same for `@AntTest`. Browsers and rows have separate generators. `@Test` seeds by file and row. Omit the seed or use `Long.MIN_VALUE` to generate new random values per run. Dates still use the current day.

[dynamic.json](../examples/src/test/resources/data/dynamic.json) uses the placeholders `${randomEmail}`, `${randomPhone}`, `${randomName}`, `${uuid}`, `${today}`, `${today:yyyyMMdd}`, `${randomDigits:6}`, and `${randomString:12}`. You can combine several placeholders in a string. Ant generates each occurrence independently when preparing data. Reading the same field or retrying the same row on the same browser preserves its value. Different browsers generate data independently. Unsupported placeholders fail during data preparation. Use a separate source for real credentials.

## Video and screenshot comparison

Set `ant.video=true` or `ANT_VIDEO=true` to record the tabs for each test invocation. Recording is off by default and independent of the three screenshot flags. After the context closes, the report links to WebM files in the run's directory. Video and traces can contain unmasked data. Use synthetic data and store artifacts in an appropriate location.

In a test extending `ant.test.AntWebTest`, prepare an approved PNG baseline and use the same viewport dimensions for the comparison.

```java
web().context().verifyVisual(java.nio.file.Path.of("baselines", "orders.png"), 0.002);
```

Ant captures the current tab's viewport with the same PNG masking rules. The threshold is a fraction from 0 to 1 of pixels allowed to differ in color. For example, 0.002 permits 2 in 1,000. Different dimensions always fail. Each comparison produces the actual screenshot, a copy of the baseline, and an image marking differences in red. A missing baseline fails the check and retains the actual screenshot. Create and approve baselines separately.

## Read the report

Each `run-*.html` includes the run ID and start time. Open a case to inspect attempts, status, and duration. A `+… ms` offset measures time from the start of the attempt to the recorded event. **Passed after failure** (**Đạt sau lỗi**) shows cases that failed on an earlier attempt and ended in PASS. **Retried** (**Có retry**) also includes cases that still fail. Use Tab and Enter to open cases or change filters.

The dashboard shows pass rates for up to 10 runs with the same case IDs, environment, and browser. Each column opens that run's HTML report. History starts with the first run using this version. **Retried** and **Slowest first** (**Chậm nhất trước**) use final case results, and the duration includes all retry attempts. Failures are grouped by the final exception type. Cases that recover after a retry are counted separately. Keep `target/ant-report/history` and the `run-*.html` files to retain history across builds. `mvn clean` removes history stored under `target`.

## Run suites, tags, and shards

From the repository root, use Java 21, Maven, and a browser compatible with the project's Playwright version. The command below runs the named classes with the `smoke` tag.

```powershell
mvn -B -ntp -f ant-reactor.xml -pl ant-web -am test "-Dsurefire.failIfNoSpecifiedTests=false" "-Dtest=AntExecution" "-Dant.suite=LoginDataTest,RunnerApiTest" "-Dant.tags=smoke" "-Dant.shard=1/2"
```

On a POSIX shell, run `sh ci/run.sh -Dant.suite=LoginDataTest,RunnerApiTest -Dant.tags=smoke -Dant.shard=1/2`. Run with `2/2` for the other half. In a separate project with `AntExecution extends ant.junit.AntRunner`, use `mvn test -Dtest=AntExecution` with the same flags.

1. The runner scans for top-level classes ending with `Test` under `target/test-classes`. `ant.suite` takes a comma-separated list of simple or fully qualified class names. Omit it to select all. Each name must match at least one class before exclusions and sharding, even with `ant.allowEmpty=true`. `ant.excludeSuite` always takes precedence.
2. `ant.shard=i/n` defaults to `1/1` and uses one-based numbering. Class assignment is `1 + Math.floorMod(fullyQualifiedName.hashCode(), n)`. All rows, browsers, and retries for one class stay together. Run each shard in a separate CI workspace to avoid sharing compilation and Surefire output.
3. Within a shard, JUnit selects cases that match at least one tag in `ant.tags` and excludes any that match a tag in `ant.excludeTags`. Use plain tags with ASCII letters, digits, underscores, dots, or hyphens. Tag expressions are unsupported. An empty string or an empty list item is invalid.
4. `ant.rerun=true` narrows selection to failures from the latest run in that shard that executed tests. Keep the same filters, browsers, and data files. For `@AntTest`, the runner uses the class, method name, original row number, and browser. A failure before row preparation can rerun the whole method or class. `@Test` uses the method name, so avoid overloads. A retry happens during a run. A rerun starts a new Maven invocation, so use a seed to reproduce random data.

The runner fails when no test runs unless `ant.allowEmpty=true`. A missing rerun file also fails. To check exit codes with the local fixture, run the second command after the first fails as expected.

```sh
sh ci/run.sh -Dant.suite=RunnerApiTest -Dant.tags=smoke -Dant.fixture.fail=true
sh ci/run.sh -Dant.suite=RunnerApiTest -Dant.rerun=true
```

In the module, `target/ant-runs/shard-i-of-n/run-*/` contains `summary.txt`, `failed.txt`, and `report/index.html` when reporting is enabled. Each run that executes tests overwrites the shard's `failed.txt`, even after a partial rerun. Failures outside the filters disappear from the latest list. Keep the original `run-*/failed.txt` for comparison. Avoid running the same shard concurrently in one workspace. Surefire counts the enclosing test, while `[AntRunner]` reports the actual number of JUnit executions. Keep reports and media local. The [workflow](../.github/workflows/ant.yml) uploads aggregate counts and prepares a build after smoke tests pass. Publication is a separate step.

```sh
docker build -t ant-framework:smoke .
docker run --rm ant-framework:smoke
```

The image uses Java 21 and runs the local API fixture by default. Browser tests run in a separate smoke job. Use the [Dockerfile](../Dockerfile) and [CI script](../ci/run.sh) from the same revision.

## Browsers and parallel execution

In [ant.properties](../examples/src/test/resources/ant.properties), `ant.browser` sets the default for `@Test` and `@AntTest`. If you set `ant.browsers`, each `@AntTest` runs every data row on each listed browser. Results and retries are tracked per browser. A regular `@Test` still runs once on `ant.browser`.

```properties
ant.browser=chromium
ant.browsers=chromium,firefox,webkit
ant.parallel=true
ant.threadCount=2
ant.session.ttlMs=900000
```

By default, tests use Chromium and run sequentially. When parallel execution is enabled, the worker count applies to test classes in each JUnit run. Cases, browsers, and retries within a class run sequentially on the same thread. Each class owns a separate Playwright instance per browser. Keep pages, locators, and browser contexts on their owning thread. To enable this strategy in another project, use [junit-platform.properties](src/test/resources/junit-platform.properties) in `src/test/resources`.

Run the following commands in PowerShell from the repository root. The first two prepare the dependencies and browsers if needed.

```powershell
mvn -f ant-core/pom.xml install
mvn -f ant-wait/pom.xml exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.args=install chromium firefox webkit"
mvn -f ant-reactor.xml -pl ant-web -am test "-Dant.parallel=true" "-Dant.threadCount=2" "-Dant.browsers=chromium,firefox,webkit"
```

## Reuse a login session

Override `sessions()` in a class implementing `AntWebFixture` to return a map from profile name to login function. Ant discovers the fixture automatically. Give each name one function and use a separate account per profile. The function should wait for login and verify it succeeded before returning. See [DemoSiteFixture](../examples/src/test/java/ant/example/fixtures/DemoSiteFixture.java) and [SessionExampleTest](../examples/src/test/java/ant/example/SessionExampleTest.java).

```java
@AntSession("demo")
class AccountTest extends AntWebTest {
    private final LoginPage login = new LoginPage();

    @AntTest
    @AntData("data/login.json")
    void seesAccount() {
        login.expectSignedInAs(AntMapData.mapData("#email"));
    }
}
```

Import `ant.junit.AntSession` and apply it to a class or method. A method annotation takes precedence. Ant logs in in a separate setup context and creates a fresh context per case from a copy of cookies, localStorage, and IndexedDB. The in-memory cache is keyed by class loader, environment, base URL, browser, and profile. After the TTL expires, the next use logs in again. To detect early revocation, override `sessionValidators()` in the fixture and return a map of profile names to `AntSessionValidator` instances. Ant invokes the validator in a temporary context restored from the cache and logs in again if it returns false. With no validator, the TTL controls refresh. `sessionStorage` is excluded. Contexts can still share the same server-side session, so use a separate profile for logout tests or tests that change account state. The demo simulates accounts using localStorage.

## Iframes, windows, and dialogs

```java
var context = web().context();
var main = context.page();
var form = main.frame("#outer").frame("iframe");
form.element("Email", AntBy.css("#email")).inputValue("test@example.test");
var popup = main.popup(openButton::clickElement);
context.switchToWindow("Details");
popup.close();
context.switchToMainWindow();
String message = main.acceptAlert(saveButton::clickElement);
main.dismissAlert(deleteButton::clickElement);
main.answerPrompt("Ant", nameButton::clickElement);
```

`frame(css).component(MyComponent.class)` binds fields within an iframe. Select a window by its exact, unique title or by zero-based index. `context.windows()` lists open tabs. `context.waitForWindow(trigger)` waits for any new tab in the context. `main.popup(trigger)` waits for a popup opened by `main`. Both return an AntPage. After switching tabs, `context.page()` returns the selected tab. Existing Page Objects remain on their original tab. Use `popup.model(MyPage.class)` for the new tab. The dialog API returns the first dialog's content and removes its listener after the action. See [BrowserControlsTest](src/test/java/ant/web/BrowserControlsTest.java).

## AntUtils

```java
String today = AntUtils.today("dd/MM/yyyy");
String time = AntUtils.now("HH:mm:ss");
String tomorrow = AntUtils.dateFromToday(1, "yyyy-MM-dd");
String later = AntUtils.addDays("28/02/2024", 1, "dd/MM/yyyy");
String email = AntUtils.randomEmail();
String id = AntUtils.uuid();
String code = AntUtils.randomDigits(6);
String name = AntUtils.randomString(10);
int count = AntUtils.randomInt(1, 11);
Path text = Path.of("target", "notes.txt");
AntUtils.writeFile(text, "Đăng nhập");
String notes = AntUtils.readFile(text);
Path file = Path.of("target", "data.xlsx");
AntUtils.writeExcel(file, "Data", List.of(List.of("Email", "Count"), List.of(email, count)));
List<List<String>> rows = AntUtils.readExcel(file, "Data");
```

Dates and times use the JVM time zone. `randomInt` excludes its upper bound. Text files use UTF-8. Excel reads support `.xls` and `.xlsx` sheets by name and return displayed strings, including cached formula results. Excel writes create a single-sheet `.xlsx` file and overwrite the destination if it exists. Pass codes with leading zeros as strings. See [AntUtilsTest](../ant-wait/src/test/java/ant/utils/AntUtilsTest.java).

### Simulated inbox, PDFs, and files

Each Ant run has an in-memory inbox. Call `AntUtils.inbox()` on the test thread and pass the inbox to a fixture if another thread needs to deliver messages. Use synthetic messages created by the test. The inbox has no mail account or server connection.

```java
var inbox = AntUtils.inbox();
int mark = inbox.mark();
inbox.deliver("demo", "confirm", "Mã thử nghiệm 001927");
var message = inbox.await("demo", "confirm", mark, java.time.Duration.ofSeconds(2));
String code = message.otp(6);
```

`await` returns the first message with an exact recipient and subject match after the recorded marker. Reading leaves the message in the inbox. A timeout throws `TimeoutException`. `otp(6)` expects exactly one six-digit sequence and preserves leading zeros. Keep codes and message content out of manual logs.

```java
var file = AntUtils.inspect(Path.of("target", "notes.txt"));
file.verifySize(expectedBytes).verifyContains("Đơn hàng");
var pdf = AntUtils.readPdf(Path.of("target", "order.pdf"));
pdf.verifyPages(2).verifyContains("Đà Nẵng");
```

`expectedBytes` is the expected size in bytes. `inspect` reads the size and modification time at the call. File `verifyContains` reads UTF-8 content when checking it. PDFBox extracts text and closes the file before returning. Image-only PDFs require separate OCR. See [InboxAndFilesTest](../ant-wait/src/test/java/ant/utils/InboxAndFilesTest.java).

## Run an example on Chromium

Run from the repository root with Java 21. If the project's Playwright version does not have Chromium installed, use the first command to install it.

```powershell
mvn -f ant-core/pom.xml install
mvn -f ant-wait/pom.xml exec:java "-Dexec.mainClass=com.microsoft.playwright.CLI" "-Dexec.args=install chromium"
mvn -f ant-reactor.xml -pl ant-web -am package
```

To run just the login example in the reactor, use the following command.

```powershell
mvn -f ant-reactor.xml -pl ant-web -am test "-Dtest=AntWebUsageExampleTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

The fixture serves HTML and handles `POST /api/login` through a Playwright route. Chromium runs the form and JavaScript and checks the UI against a simulated response. The fixture also replaces the button during input to exercise locator resolution against the new node. If `ant.captureOnSuccess=true`, passing tests save `ant-web/target/ant-artifacts/<case-name>-<id>/screenshot.png`. JUnit results are under `ant-web/target/surefire-reports/`.

## Use Ant in other tests

- Configuration precedence runs from JVM properties to environment variables, the environment file, `ant.properties`, legacy `ant-web.properties`, and defaults. For example, `-Dant.baseUrl=https://staging.example.test` can override the file's URL. If a test uses `@AntWebTest(baseUrl = "...")`, the annotation value is the final fallback for `ant.baseUrl`.
- Configure `ant.headless`, `ant.actionTimeoutMs`, `ant.navigationTimeoutMs`, `ant.assertionTimeoutMs`, `ant.captureOnFailure`, and `ant.captureOnSuccess`. The corresponding environment variables are `ANT_HEADLESS`, `ANT_ACTION_TIMEOUT_MS`, `ANT_NAVIGATION_TIMEOUT_MS`, `ANT_ASSERTION_TIMEOUT_MS`, `ANT_CAPTURE_ON_FAILURE`, and `ANT_CAPTURE_ON_SUCCESS`.
- A test or `@BeforeEach` can accept an `AntWeb` parameter when it needs another tab or a fixture. Use `web.context().newPage().model(LoginPage.class)` to create the same Page Object type on a different tab.
- On failure with `ant.captureOnFailure=true`, Ant writes a screenshot under `ant-web/target/ant-artifacts/` and preserves the original failure. With tracing enabled, the directory also contains `trace.zip`. Tests in a class reuse the browser. Each case has its own context, tab, and components.

## XPath alternatives and parameters

Set `type = AntType.XPATH` and join valid XPath expressions with `|` in left-to-right priority order. Use `{{PARAM1}}` and `{{PARAM2}}` in argument order. The example belongs in a class extending AntWebPage or AntComponent.

```java
import ant.utils.AntUtils;

@WebElement(value = "//button[@name={{PARAM1}}]"
        + " | //a[@data-id='v2-{{PARAM1}}']"
        + " | //div[contains(normalize-space(.), {{PARAM2}})]",
        type = AntType.XPATH)
private AntWebElement buttonTemplate;

public void save() {
    AntWebElement button = AntUtils.setWebElementByParam(buttonTemplate, "save", "Lưu");
    button.clickElement();
}
```

Use `buttonTemplate.withParams("save", "Lưu")` or `buttonTemplate.withParams("save", AntMapData.mapData("#label"))`. Ant builds a new locator and leaves the template intact. This also applies to `AntWebElements` and `page.element("Save", AntBy.xpath(...))`. With `within`, pass one parameter set for both the parent and child chains. The same placeholder can appear in several alternatives.

Parameters are XPath string values. Ant escapes single and double quotes, including in templates such as `'v2-{{PARAM1}}'`. For a numeric position, use `[position()=number({{PARAM1}})]`. Parameters cannot stand for tag names, operators, or XPath expressions. Missing, extra, or null arguments raise an error. Keep secrets out of locators because Playwright can show interpolated XPath in traces and errors.

`getText()` reads the first visible element in DOM order from the first alternative with a visible match. Waits and assertions evaluate each alternative as described below.

For actions, Ant checks alternatives from left to right and elements within each alternative in DOM order. This also applies to `within`, `findChild()`, and actions on table rows, cells, headers, and pagination buttons.

| Method | Eligibility |
| --- | --- |
| `clickElement()`, `sortBy()`, `nextPage()` | The element is visible, stable, enabled, and receives pointer events at the click point |
| `inputValue()`, `typeText()` | The field is editable and can receive focus. The field and its enclosing iframes must be outside `inert` regions and within the blocking dialog for the respective document, if present |
| `pressKey()` | The element is enabled and focusable, with the same `inert` and modal rules across the iframe chain |
| `selectOptionByValue()` | The select is actionable and contains an enabled option with the specified value |
| `getInputValue()` | The value is readable, even if the field is locked |
| `AntWait.scrollIntoView()` | The element is visible and stable |
| `AntWait.scrollBy()` | The region can scroll in the requested direction |
| `AntWait.toBeClickable()`, `AntAssert.verifyClickable()`, `AntSoftAssert.verifyClickable()` | Same eligibility as a click. These methods check it without dispatching a click |

If no alternative qualifies, Ant starts checking from the beginning within the shared `ant.actionTimeoutMs` or the wait or assertion timeout. After dispatch, a failure propagates to the test to avoid sending the action twice. [Action tests](src/test/java/ant/web/XPathActionTest.java)

### XPath conditions in AntWait, AntAssert, and AntSoftAssert

For an `AntWebElement` with several XPath alternatives, each call checks from left to right within one timeout. For example, `AntAssert.verifyText(status, "Ready")` can pass when the first alternative displays "Loading" and a later one displays "Ready". A passing check does not lock the next call to the same alternative. Use a specific locator when several checks must target the same node.

| Condition | When it passes |
| --- | --- |
| Text, value, attribute, class, CSS, viewport, enabled, disabled, editable, checked, unchecked | At least one visible element matches, including another element within the same alternative |
| Visible / invisible | At least one match is visible / no matches are visible |
| Present, attached / not present, detached | At least one node exists in the DOM, including hidden nodes / no nodes remain across all alternatives |
| Count > 0 on AntWebElement | One alternative matches exactly the requested number of nodes, including hidden nodes |
| Count = 0 | All alternatives are empty |
| Count on AntWebElements | The count applies to the entire list |

On timeout, AntWait returns false, AntAssert throws, and AntSoftAssert records one failure for the call. [Condition tests](src/test/java/ant/web/XPathConditionTest.java)

Ant reevaluates the choice each time Playwright resolves the locator. A `|` inside a string, parameter, parentheses, or brackets keeps its XPath meaning. Use `(xpath1 | xpath2)[1]` to select the first node in DOM order. An `AntWebElements` field returns the union of all nodes, including hidden ones. A single XPath retains strict mode. With `within`, prefer `.//` for each alternative. Ant also rewrites leading `//` to `.//` in scoped alternatives.

`AntWebTest` registers the selectors automatically. When creating an `AntWebSession` outside JUnit, call `AntWebSession.registerSelectors(playwright)` once per Playwright instance before creating the first page.

[Test DOM changes across three versions](src/test/java/ant/web/XPathVersionTest.java)

## Data-driven tests and retries

Use `@Test` for a single JSON object. In a class extending `ant.test.AntWebTest`, use `@AntTest` for per-row execution or retries. [LoginDataTest](../examples/src/test/java/ant/example/LoginDataTest.java) runs [two data sets](../examples/src/test/resources/data/login-cases.json) and checks HTTP 200 and 401.

```java
import ant.junit.AntRetry;
import ant.junit.AntTest;
import ant.data.AntData;
import static ant.data.AntMapData.mapData;

// Trong lớp test, login là field new LoginPage()
@AntTest
@AntRetry(maxRetries = 1, delayMillis = 200)
@AntData("data/login-cases.json")
void verifyLogin() {
    login.checkInputs()
         .inputEmail(mapData("#account.email"))
         .inputPassword(mapData("#account.password"))
         .submitExpecting(Integer.parseInt(mapData("#status")));
}
```

JSON can be an object or a non-empty array of objects. `caseName` appears in JUnit and HTML, so use a label without personal data. `#account.email` reads a nested field and prefers an exact literal key when present. Each row and retry gets a new browser context and runs setup and teardown.

For `@AntTest`, `ant.retry=0` disables retry by default. `ant.retry.delayMillis` sets the delay. `@AntRetry` overrides the number of additional attempts. Enable retries only for operations that are safe to repeat. Ant handles Playwright TimeoutError, SocketTimeoutException, and ConnectException thrown directly from the test body. Assertion failures, configuration errors, setup, and teardown do not trigger retries. JUnit marks attempts followed by a retry as aborted. HTML records the final result per row and retains attempt history. Use the configured SAME_THREAD mode so JUnit completes the current attempt before starting the next one.

## Lists and soft assertions

```java
@WebElement(value = "input", within = "form")
private AntWebElements inputs;

public void checkForm() {
    AntSoftAssert.verifyCount(inputs, 2);
    AntSoftAssert.verifyVisible(inputs.first());
    AntSoftAssert.verifyEnabled(inputs.last());
}
```

`AntWebElements` uses zero-based indexes. `get(i)`, `first()`, `last()`, and `findByText(text)` return an AntWebElement at the time of the operation. `filterVisible()` and `filterByText(fragment)` return dynamic lists. `size()`, `isEmpty()`, `getAllTexts()`, and `getAllValues()` read the current state. Use `AntWait.toHaveCount(inputs, 2)` to wait for a count. `clickElementAt(i)` clicks the element at index i.

`ant.assertions.AntSoftAssert` collects assertion failures per case. AntWebExtension reports them at the end of the case. Call `assertAll()` to check earlier. If a primary failure already exists, Ant attaches the assertion failures to it. Browser action failures still propagate immediately.

## HTML reports

`ant.report.enabled=true` and `ant.report.directory=target/ant-report` enable reporting for cases that open an Ant Web session. Open `ant-web/target/ant-report/index.html` after running Maven. Each JUnit run also writes a `run-*.html` file. Search by name or step, filter by status, and open a row for details. Internal tests that run nested JUnit sessions produce separate reports. Web counts exclude other modules' unit tests and errors that occur before the session opens.

Screenshots and traces follow the capture flags. If you move a report, preserve the relative layout of `ant-report` and `ant-artifacts`. Screenshots, traces, and case names can contain private data. Reports record the exception type and omit exception messages and entered values.

Run just the login demo from the repository root in PowerShell.

```powershell
mvn -f ant-reactor.xml -pl ant-web -am test "-Dtest=LoginDataTest,AntWebUsageExampleTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

## Record business steps with AntStep

Apply `ant.core.AntStep` to methods of a class extending `AntWebPage` or `AntComponent`. Continue instantiating the page with `new LoginPage()`. Use fixed step names and keep private data out of them.

```java
@AntStep("Nhập email")
public LoginPage inputEmail(String value) {
    email.inputValue(value);
    return this;
}
```

Within an AntCore session, each call emits STEP START, then STEP PASS or STEP FAIL with the duration. Exceptions propagate unchanged. `AntEvent.steps()` stores the step path from outermost to innermost, including the current step. Events omit parameter names, argument values, and return values. For example, [LoginPage](../examples/src/test/java/ant/example/pages/LoginPage.java) calls [AccountComponent](../examples/src/test/java/ant/example/components/AccountComponent.java) to verify the email within the login check step.

This module's Maven Surefire configuration enables the AspectJ Java agent in [pom.xml](pom.xml). It is available when running tests with Maven. For direct JUnit runs from an IDE or another project, add `-javaagent:<path-to-aspectjweaver-1.9.22.1.jar>` to the test JVM options. Without the agent, methods execute without emitting STEP events. The weaving scope is defined in [aop.xml](src/main/resources/META-INF/aop.xml).

## Context, events, and logging

Within each case, `AntCore.config()` reads settings through `getString(key)`, `getBoolean(key, fallback)`, `getInt(key, fallback)`, and `getDuration(key, fallbackMillis)`. For example, `AntCore.config().environment()` returns the environment name. `AntCore.events().subscribe(events::add)` receives subsequent events on the test thread and returns an `AutoCloseable` subscription. Ant clears the context after closing the web session.

`AntLogger.debug/info/warn/error` logs to the console. `ant.log.level` accepts DEBUG, INFO, WARN, ERROR, or OFF. Automatic logs include action name, element name, status, and duration. Automatic events omit entered values, response bodies, and exception messages. Keep secrets out of element names, column names, and manual logs. Traces, screenshots, and JUnit diagnostics can contain private data.

## HTML tables with AntWebElement

Declare `@WebElement("#users") private AntWebElement users;` as you would any other element. Data rows have `td` cells in `tbody` and are numbered from 1. Column names must be unique in the first header row. Merged cells and div-based grids are unsupported. Wait for the table to load before reading lists or counts.

```java
int rows = users.getRowCount();
int columns = users.getColumnCount();
String first = users.getCellText(1, "Name");
List<String> names = users.getColumnValues("Name");
users.findRow("Name", "Bob").getCell("Action").findChild(".edit").clickElement();
users.sortBy("Name");
users.nextPage("tfoot .next");
```

`sortBy` clicks the header once. `nextPage` takes a CSS selector for a button inside the table. For external pagination, declare a separate button and call `clickElement()`. Wait for new content with AntWait or AntAssert after the action. [Chromium test](src/test/java/ant/web/ElementTableTest.java)
