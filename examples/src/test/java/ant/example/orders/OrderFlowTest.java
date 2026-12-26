package ant.example.orders;

import ant.assertions.AntAssert;
import ant.assertions.AntSoftAssert;
import ant.data.AntData;
import ant.data.AntDataContext;
import ant.junit.AntTest;
import ant.test.AntWebTest;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;
import static ant.data.AntMapData.mapData;

class OrderFlowTest extends AntWebTest {
    private final OrderPage orderPage = new OrderPage();

    @AntTest @AntData("data/order.json")
    void confirmOrderAcrossWebAndApi() {
        var orders = new OrdersApi();
        var cookies = web().context().cookies(orders.url(), "order_session", "order_confirmed");
        var created = orders.create();
        AntAssert.verifyEquals(1, cookies.toWeb(created));
        var submissions = new AtomicInteger();
        try (var registration = web().context().page().network().onRequest(request -> {
            String path = URI.create(request.url()).getPath();
            if (request.method().equals("POST") && path.startsWith("/ui/orders/") && path.endsWith("/confirm")) {
                submissions.incrementAndGet();
            }
        })) {
            orderPage.confirm(orders.url());
        }
        org.junit.jupiter.api.Assertions.assertEquals(1, submissions.get());
        orders.verifyDatabase();
        var saved = orders.readConfirmed(cookies);
        AntSoftAssert.verifyEquals(AntDataContext.get("uiStatus"), saved.status());
        AntSoftAssert.verifyEquals(mapData("#reference"), saved.id());
        AntSoftAssert.verifyEquals(mapData("#product"), saved.product());
        AntSoftAssert.verifyEquals(Integer.parseInt(mapData("#quantity")), saved.quantity());
    }
}
