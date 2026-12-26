package ant.example.orders;

import ant.api.*;
import ant.core.AntStep;
import ant.data.AntDataContext;
import ant.config.AntEnvironment;
import ant.database.AntDatabase;
import ant.assertions.AntAssert;
import ant.web.AntCookieBridge;
import static ant.data.AntMapData.mapData;

final class OrdersApi extends AntApiService {
    private final AntAPI.Client client;
    private final AntSchema schema = AntSchema.resource("schemas/order.json");

    OrdersApi() { client = AntAPI.service("demo-orders"); }
    String url() { return AntEnvironment.current().service("demo-orders"); }

    @AntStep("Tạo đơn hàng bằng API")
    AntResponse create() {
        AntDataContext.put("reference", mapData("#reference"));
        return client.post("/api/orders").bodyTemplate("requests/create-order.json")
                .send().verifyStatus(201).verifySchema(schema)
                .verifyJson("$.status", "PENDING").save("$.id", "orderId");
    }

    @AntStep("Kiểm tra bản ghi đã commit bằng JDBC")
    void verifyDatabase() {
        try (var db = AntDatabase.named("demo-orders")) {
            var row = db.one("SELECT product, quantity, status FROM orders WHERE id = ?", AntDataContext.get("orderId"));
            AntAssert.verifyEquals("CONFIRMED", row.get("status"));
            AntAssert.verifyEquals(AntDataContext.get("uiStatus"), row.get("status"));
            AntAssert.verifyEquals(mapData("#product"), row.get("product"));
            AntAssert.verifyEquals(Integer.parseInt(mapData("#quantity")), row.get("quantity"));
            AntDataContext.put("dbStatus", row.get("status"));
        }
    }

    @AntStep("Đối chiếu API với dữ liệu JDBC")
    OrderServer.Order readConfirmed(AntCookieBridge cookies) {
        String path = "/api/orders/" + AntDataContext.get("orderId");
        client.get(path).send().verifyStatus(403);
        return cookies.toApi(client.get(path)).send().verifyStatus(200)
                .verifySchema(schema).verifyJson("$.status", AntDataContext.get("dbStatus")).as(OrderServer.Order.class);
    }

    @AntStep("Đọc lại trạng thái từ API")
    OrderServer.Order read() {
        return client.get("/api/orders/" + AntDataContext.get("orderId"))
                .send().verifyStatus(200).verifySchema(schema).as(OrderServer.Order.class);
    }
}
