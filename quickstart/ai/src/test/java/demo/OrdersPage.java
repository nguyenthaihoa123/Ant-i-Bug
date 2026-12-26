package demo;

import ant.assertions.AntAssert;
import ant.web.AntWebElement;
import ant.web.AntWebPage;
import ant.web.WebElement;

final class OrdersPage extends AntWebPage {
    @WebElement("#order-id") private AntWebElement orderId;
    @WebElement("#lookup") private AntWebElement lookup;
    @WebElement("#status") private AntWebElement status;

    void lookUp(String baseUrl, String id) {
        page().open(baseUrl + "/");
        orderId.inputValue(id);
        lookup.clickElement();
    }

    void verifyStatus(String expected) {
        AntAssert.verifyText(status, expected);
    }
}
