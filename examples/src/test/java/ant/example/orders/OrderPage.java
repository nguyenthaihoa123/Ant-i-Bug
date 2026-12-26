package ant.example.orders;

import ant.core.AntStep;
import ant.data.AntDataContext;
import ant.assertions.AntAssert;
import ant.web.*;
import static ant.data.AntMapData.mapData;

final class OrderPage extends AntWebPage {
    @WebElement("#reference") private AntWebElement reference;
    @WebElement("#product") private AntWebElement product;
    @WebElement("#status") private AntWebElement status;
    @WebElement(value = "//button[@id='legacy'] | //button[@id='confirm']", type = AntType.XPATH)
    private AntWebElement confirm;

    @AntStep("Xác nhận đơn hàng trên giao diện")
    void confirm(String baseUrl) {
        String id = AntDataContext.get("orderId");
        page().open(baseUrl + "/?id=" + id);
        AntAssert.verifyText(reference, id);
        AntAssert.verifyText(product, mapData("#product"));
        AntAssert.verifyText(status, "PENDING");
        var response = page().network().waitForResponse("POST", "/ui/orders/" + id + "/confirm", confirm::clickElement);
        AntAssert.verifyEquals(200, response.status());
        AntAssert.verifyText(status, "CONFIRMED");
        AntDataContext.put("uiStatus", status.getText());
    }
}
