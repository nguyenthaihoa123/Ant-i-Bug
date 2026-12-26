package ant.example.components;

import ant.core.AntStep;

import ant.assertions.AntAssert;
import ant.web.AntComponent;
import ant.web.AntType;
import ant.web.AntWebElement;
import ant.web.WebElement;

public final class AccountComponent extends AntComponent {
    @WebElement(value = "account", type = AntType.TEST_ID)
    private AntWebElement panel;

    @WebElement(value = "signed-in-email", type = AntType.TEST_ID, within = "panel")
    private AntWebElement signedInEmail;

    @AntStep("Xác nhận email tài khoản")
    public void expectSignedInAs(String expectedEmail) {
        AntAssert.verifyVisible(signedInEmail);
        AntAssert.verifyText(signedInEmail, expectedEmail);
    }
}
