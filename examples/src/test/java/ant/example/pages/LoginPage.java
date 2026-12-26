package ant.example.pages;

import ant.core.AntStep;
import ant.assertions.AntSoftAssert;
import ant.web.AntWebElements;

import ant.assertions.AntAssert;
import ant.example.components.AccountComponent;
import ant.web.AntType;
import ant.web.AntWebElement;
import ant.web.AntWebPage;
import ant.web.InjectComponent;
import ant.web.WebElement;


public final class LoginPage extends AntWebPage {
    @WebElement(value = "login-form", type = AntType.TEST_ID, name = "Form đăng nhập")
    private AntWebElement form;

    @WebElement(value = "input", within = "form")
    private AntWebElements inputs;

    @AntStep("Kiểm tra các ô đăng nhập")
    public LoginPage checkInputs() {
        AntSoftAssert.verifyCount(inputs, 2);
        AntSoftAssert.verifyVisible(inputs.first());
        AntSoftAssert.verifyEnabled(inputs.last());
        return this;
    }

    @WebElement(value = ".//input[@name='email']", type = AntType.XPATH, within = "form")
    private AntWebElement email;

    @WebElement(value = "Password", type = AntType.LABEL, within = "form")
    private AntWebElement password;

    @WebElement(value = {"xpath=.//button[@id='legacy-login']", "testId=sign-in", "css=button[type=submit]"}, within = "form")
    private AntWebElement signInButton;

    @WebElement(value = "login-loading", type = AntType.TEST_ID)
    private AntWebElement loading;

    @InjectComponent
    private AccountComponent account;

    @Override
    protected String entryPath() {
        return "/login";
    }

    @AntStep("Nhập email")
    public LoginPage inputEmail(String value) {
        email.inputValue(value);
        return this;
    }

    @AntStep("Nhập mật khẩu")
    public LoginPage inputPassword(String value) {
        password.inputValue(value);
        return this;
    }

    public LoginPage submit() {
        return submitExpecting(200);
    }

    @AntStep("Gửi yêu cầu đăng nhập")
    public LoginPage submitExpecting(int expectedStatus) {
        var response = page().network().waitForResponse("POST", "/api/login", signInButton::clickElement);
        AntAssert.verifyEquals(expectedStatus, response.status(), "Mã phản hồi đăng nhập");
        AntAssert.verifyInvisible(loading);
        return this;
    }

    @AntStep("Kiểm tra đăng nhập thành công")
    public void expectSignedInAs(String expectedEmail) {
        account.expectSignedInAs(expectedEmail);
    }
}
