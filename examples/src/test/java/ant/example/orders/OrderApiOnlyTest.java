package ant.example.orders;

import ant.api.AntAPI;
import ant.assertions.AntAssert;
import ant.data.AntData;
import ant.junit.AntTest;
import ant.test.AntApiTest;

class OrderApiOnlyTest extends AntApiTest {
    @AntTest @AntData("data/order.json")
    void createAndReadWithoutBrowser() {
        var api = new OrdersApi();
        AntAPI.at(api.url()).get("/api/orders").send().verifyStatus(401);
        api.create();
        AntAssert.verifyEquals("PENDING", api.read().status());
    }
}
