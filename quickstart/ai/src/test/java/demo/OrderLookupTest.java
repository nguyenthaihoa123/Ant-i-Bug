package demo;

import ant.api.AntAPI;
import ant.config.AntEnvironment;
import ant.data.AntData;
import ant.junit.AntTest;
import ant.test.AntWebTest;

class OrderLookupTest extends AntWebTest {
    private final OrdersPage orders = new OrdersPage();

    @AntTest @AntData("data/orders.json")
    void showsReadyForKnownOrder() {
        AntAPI.service("quickstart-orders").get("/api/orders/demo-100").send()
                .verifyStatus(200).verifyJson("$.status", "READY");
        orders.lookUp(AntEnvironment.current().service("quickstart-orders"), "demo-100");
        orders.verifyStatus("READY");
    }
}
