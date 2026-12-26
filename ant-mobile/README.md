# Ant Mobile

This Java 21 module uses Appium's W3C HTTP protocol. Each `AntMobile.run` call opens a separate session, sets implicit wait to zero, and sends DELETE on exit even if setup after session creation or a test action fails. To retry the full case, start a new run. Keep objects on their owning thread. For parallel runs on physical devices, give each worker a separate device and an Appium server with separate driver ports.

## Run local tests

```powershell
mvn -B -ntp -f ant-reactor.xml -pl ant-mobile -am test "-Dtest=MobileTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

[MobileTest](src/test/java/ant/mobile/MobileTest.java) simulates Appium over loopback and verifies the client protocol. [NativeSmoke](src/test/java/ant/mobile/NativeSmoke.java) is an opt-in example that uses `@AntData`, `AntDataExtension`, a page, a component, and `AntAssert`.

## Run on an authorized test device

Set up Appium with UiAutomator2 or XCUITest on the test host. Configure the test project's `ant.properties` or use `ANT_MOBILE_SERVER` (base URL without credentials), `ANT_MOBILE_PLATFORM` (Android or iOS), `ANT_MOBILE_UDID`, and `ANT_MOBILE_APP` (APK or app path on the host). Use an app fixture with a panel, name field, Save button, and result showing Saved, as expected by the example locators. Update the locators for your fixture before enabling the test.

```powershell
mvn -B -ntp -f ant-reactor.xml -pl ant-mobile -am test "-Dtest=NativeSmoke" "-Dant.mobile.deviceSmoke=true" "-Dsurefire.failIfNoSpecifiedTests=false"
```

Use `mobile.page(Home.class)` with a default constructor. An `@Native` field accepts a `NativeElement`, `List<NativeElement>`, or component. Locator alternatives use `id=`, `accessibility id=`, or `xpath=` in priority order. Start component XPath expressions with `.//`. Tap, type, and text resolve the element again on every call. All lookups for one action share `ant.mobile.timeoutMs` (5000 by default), and the action sends one command with a separate HTTP timeout. Tap requires a visible, enabled element. Type also checks for an Android EditText or a supported iOS input type. Visibility and enabled state do not indicate whether the element is covered. Lists count elements visible at lookup time.

Each run creates a `mobile-*` directory under `ant.report.directory` (default `target/mobile`). Use fixed step labels in `mobile.step` and register listeners through `AntCore.events()` inside the flow. `ant.captureOnStep` and `ant.captureOnSuccess` default to off. `ant.captureOnFailure` defaults to on. Full-screen captures can contain private data. Use synthetic data, disable all three flags if needed, keep artifacts local, and avoid HTTP logging that includes payloads.
