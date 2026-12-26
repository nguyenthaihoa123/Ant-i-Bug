# Ant API

The `ant-framework-api` module uses the Java 21 HTTP client, Jackson, Jayway JSONPath, and NetworkNT JSON Schema. You can call `AntAPI.at(baseUrl)` directly with ant-api and ant-core. The JUnit base classes `ant.test.AntApiTest` and `ant.test.AntWebTest` live in ant-web and share a test lifecycle. AntApiTest skips Playwright and web fixture setup and runs once per JSON row even when multiple browsers are configured.

## Run the demo

From the repository root, run the following commands in PowerShell with the Playwright browser already installed.

```powershell
mvn -f ant-reactor.xml -pl ant-web -am test "-Dtest=OrderApiOnlyTest,OrderFlowTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-Dant.browsers=chromium,firefox,webkit" "-Dant.parallel=true"
```

- [OrderFlowTest](../examples/src/test/java/ant/example/orders/OrderFlowTest.java) creates an order, transfers a cookie to the browser, confirms the order in the UI, checks the database record with [AntDatabase](../ant-database/README.md), and sends the confirmation cookie back to the API. The initial HTTP 403 before the cookie transfer is an expected negative check.
- [OrderApiOnlyTest](../examples/src/test/java/ant/example/orders/OrderApiOnlyTest.java) checks for HTTP 401 without authentication, then creates and reads an order with a bearer token.
- [OrdersApi](../examples/src/test/java/ant/example/orders/OrdersApi.java) defines the API business operations. Extend `AntApiService` to have AspectJ record `@AntStep` calls as it does for Page Objects.
- [OrderPage](../examples/src/test/java/ant/example/orders/OrderPage.java) uses XPath alternatives and AntNetwork to wait for the confirmation response.
- The [demo server](../examples/src/test/java/ant/example/orders/OrderServer.java) binds to `127.0.0.1` on a random port and uses an in-memory H2 database. [OrdersFixture](../examples/src/test/java/ant/example/orders/OrdersFixture.java) closes resources after the test. The demo uses simulated data and authentication.
- Open `ant-web/target/ant-report/index.html` and look for `OrderFlowTest` or `OrderApiOnlyTest`.

## Fixtures, tokens, and environments

Define a concrete class that implements `AntApiFixture` and has a no-argument constructor. AntWebTest and AntApiTest discover fixtures on the classpath. Register each name once. Ant creates an instance per test invocation, calls `create` on first use, and calls `close` after the test even if it fails. Initialize resources in `create`. Use `AntAPI.service("orders")` to get the configured client. If no fixture has that name, Ant reads `ant.service.orders.baseUrl` from [AntEnvironment](../ant-core/src/main/java/ant/config/AntEnvironment.java).

```java
public final class OrdersFixture implements AntApiFixture {
    public String name() { return "orders"; }
    public AntAPI.Client create(AntEnvironment env) {
        var client = AntAPI.at(env.service("orders"));
        var tokens = AntTokenManager.clientCredentials(client, "/oauth/token",
                env.get("ant.orders.clientId"), env.get("ant.orders.clientSecret"), "orders");
        return client.auth(tokens);
    }
}
```

The manager fetches the token when sending a request, caches it, and refreshes it before expiration using `expires_in` in seconds. By default, the refresh lead time is the smaller of 30 seconds and half the token lifetime. You can use a supplier returning `AntTokenManager.Token` or explicitly call `refresh` or `invalidate`. Use one manager per environment and identity. An HTTP 401 does not trigger automatic request replay.

## Data mapping and cookies

`AntRequest.bodyTemplate("requests/create-order.json")` uses a [JSON template](../examples/src/test/resources/requests/create-order.json). `AntDataMapping.parse(json)` or `resource(path)` recognizes placeholders in string values. `{{data:quantity}}` reads an AntData field, `{{context:reference}}` reads a runtime value, and `{{env:ant.environment}}` reads configuration. A standalone placeholder preserves a number, boolean, object, or array. A placeholder embedded in a string takes a scalar. Ant parses JSON before substitution to preserve special characters. AntData Dynamic still resolves `${randomDigits:6}` in input data files.

```java
var cookies = web().context().cookies(baseUrl, "order_session", "order_confirmed");
cookies.toWeb(created);
var response = cookies.toApi(client.get("/api/orders/" + id)).send();
```

Transfer cookies explicitly by name and use URLs with the same origin. The bridge rejects Set-Cookie values whose domain differs from the host. Browser cookies follow browser domain and path rules and are shared across ports. Use a separate browser context for each test. A full cookie jar is a separate concern. Use simulated tokens in the demo. Screenshots, traces, and third-party error messages can contain private data.

## Call an API from a test project

Store configuration in the test environment file and keep credentials out of source control.

```properties
ant.api.baseUrl=https://api.example.test/v1
ant.api.timeoutMs=15000
```

During an Ant test, the static `AntAPI.get/post/put/patch/delete` methods and `AntAPI.configured()` read `ant.api.baseUrl` and fall back to `ant.baseUrl`. Paths resolve under the base URL even when they start with `/`. Use `AntAPI.at(url).timeout(Duration.ofSeconds(10))` for a separate URL. The client leaves redirects and browser cookie synchronization to the caller.

```java
var api = AntAPI.configured().auth(AntAuth.bearer(token));
AntResponse created = api.post("/orders")
        .header("Accept", "application/json")
        .body(Map.of("product", AntMapData.mapData("#product"), "quantity", 2))
        .send()
        .verifyStatus(201)
        .verifySchema(AntSchema.resource("schemas/order.json"))
        .verifyJsonPresent("$.id")
        .verifyJson("$.status", "PENDING")
        .save("$.id", "orderId");

var result = api.get("/orders")
        .query("id", AntDataContext.get("orderId"))
        .send().verifyStatus(200);
```

`AntRequest` provides a separate builder for each operation. `body(Object)` serializes JSON and sends a `String` as raw JSON. You can also use `raw(text, mediaType)` or `form(map)`. `send()` returns 4xx and 5xx responses for negative tests. Call `verifyStatus` to check the result. API PASS in the report means the request received a response. ASSERT events show the status and schema check results.

AntAuth supports bearer, basic, `apiKey(header, key)`, and OAuth2 client credentials. `AntAuth.clientCredentials(authServer, "/token", clientId, secret, scope)` sends a form, reads `access_token`, and creates bearer authentication. This method does not refresh tokens. Use HTTPS for external services and load secrets from a secret store or the runtime environment.

## Responses and data shared across steps

- `response.body()` reads UTF-8. Use `bytes()` for binary data. Other accessors include `header(name)`, `headers()`, `statusCode()`, `elapsed()`, `isSuccessful()`, and `as(MyRecord.class)` for typed deserialization.
- Query JSON with `response.json().getString("$.id")`, `getInt`, `getBoolean`, `get(path, type)`, `exists`, or `getList("$.items[*].id", String.class)`. You can also use `AntJsonPath.parse(json)` on its own.
- `AntSchema.parse(json)` and `AntSchema.resource(path)` accept JSON Schema 2020-12 and support references within the same document. `violations(json)` returns paths and violation types. `verify(json)` throws on invalid input.
- `AntDataContext.put(key, value)` and `get(key, MyType.class)` share non-null values across API and web steps in the same run. `get(key)` expects a string. The context also provides `contains`, `remove`, and `clear`. A retry starts with an empty context and preserves AntData for the input row. Keep secrets out of step names, case labels, and assertion messages.
- Use `AntSoftAssert.verifyEquals(expected, response.json().getString(path))` to collect failures. `@AntRetry` on `@AntTest` can rerun the full case on connection errors or HTTP timeouts. Enable it only for operations that are safe to repeat. Failed assertions and HTTP 4xx/5xx responses do not automatically trigger retries.
