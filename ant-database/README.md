# AntDatabase

The Maven module `ant:ant-framework-database` uses JDBC on Java 21. Add the JDBC driver for your database to the test project. The demo uses H2 as a test dependency.

## Configure an environment

Set `ant.environment=sit` in `ant.properties`, then configure `environments/sit.properties`. The following example configures an application database and the orders API.

```properties
ant.service.orders.baseUrl=https://orders.example.test
ant.db.orders.url=jdbc:postgresql://localhost:5432/orders
ant.db.orders.user=ant_reader
```

Supply the password through `ANT_DB_ORDERS_PASSWORD`. Prefer a read-only account for verification queries. `AntEnvironment.current()` uses AntConfig's precedence. `set(key,value)` overrides a setting for the current run, leaving the file and JVM settings intact. The demo uses this to give each worker its own local database name and URL.

## Database operations

```java
try (var db = AntDatabase.named("orders")) {
    var row = db.one("SELECT product, status FROM orders WHERE id = ?", AntDataContext.get("orderId"));
    AntAssert.verifyEquals("CONFIRMED", row.get("status"));
    AntDataContext.put("dbStatus", row.get("status"));
}
```

- `connect(url)`, `connect(url,user,password)`, or `connect(dataSource)` opens a connection. Close it with try-with-resources and keep each connection on one thread.
- `query(sql, params...)` returns a list of maps with case-insensitive column names. Use distinct aliases when column names would collide.
- `one(sql, params...)` requires exactly one row. `scalar(Long.class, sql, params...)` requires one row and one column. The Java type must match the value returned by the driver.
- `update(sql, params...)` returns the number of affected rows. Bind data with `?` placeholders.
- `transaction(tx -> tx.update(...))` commits when the callback completes and rolls back if it throws. Nested transactions are unsupported. To roll back on a failed soft assertion, call `AntSoftAssert.assertAll()` before leaving the callback.
- AntReport records the JDBC operation type, duration, and status. Keep passwords out of URLs, labels, and assertion messages.

## Demo

[OrdersFixture](../examples/src/test/java/ant/example/orders/OrdersFixture.java) creates a loopback server and a separate in-memory H2 database. [OrderFlowTest](../examples/src/test/java/ant/example/orders/OrderFlowTest.java) uses a second JDBC connection to verify the committed record. After the test, the fixture stops the server and closes the last database connection, which discards the demo data.

[Run the web and API demo](../ant-api/README.md) · [Transaction tests](src/test/java/ant/database/AntDatabaseTest.java)
