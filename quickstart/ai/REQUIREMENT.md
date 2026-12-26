# Orders lookup contract

The local fixture serves an order lookup form at `/` and an API at `GET /api/orders/{id}`.

| Scenario | API outcome | Browser outcome |
| --- | --- | --- |
| Known order `demo-100` | HTTP 200 with `status = READY` | After lookup, the status reads `READY` |
| Unknown order ID | HTTP 404 with `code = ORDER_NOT_FOUND` | After lookup, the status reads `Order not found` |

The starter tests the known-order scenario. Use a synthetic ID for the unknown-order case. Reuse `OrdersFixture` and `OrdersPage` so the test exercises the same fixture and UI the starter already uses.
