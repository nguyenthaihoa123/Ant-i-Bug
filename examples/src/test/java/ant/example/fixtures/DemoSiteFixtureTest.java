package ant.example.fixtures;

import ant.assertions.AntAssert;
import ant.data.AntData;
import ant.data.AntMapData;
import ant.test.AntWebTest;
import ant.web.AntBy;
import ant.web.AntPage;
import ant.web.AntWebElement;
import org.junit.jupiter.api.Test;

class DemoSiteFixtureTest extends AntWebTest {
    @Test
    @AntData("data/public-page.json")
    void servesTheLoginPageOnANewTabWithoutCredentialsInTheCase() {
        AntPage tab = web().context().newPage();
        tab.open(DemoSiteFixture.ORIGIN + "/login");

        AntAssert.verifyText(tab.element("Tiêu đề đăng nhập", AntBy.css("form h1")),
                AntMapData.mapData("#heading"));
    }

    @Test
    @AntData("data/login-rejected.json")
    void rejectsCredentialsOutsideTheDemoAccounts() {
        AntPage tab = web().context().page();
        tab.open(DemoSiteFixture.ORIGIN + "/login");
        tab.element("Email", AntBy.label("Email")).inputValue(AntMapData.mapData("#email"));
        tab.element("Mật khẩu", AntBy.label("Password")).inputValue(AntMapData.mapData("#password"));
        AntWebElement submit = tab.element("Nút đăng nhập", AntBy.testId("sign-in"));

        var response = tab.waitUntil().forResponse(
                candidate -> candidate.url().equals(DemoSiteFixture.ORIGIN + "/api/login"), submit::clickElement);

        AntAssert.verifyEquals(401, response.status());
        AntAssert.verifyVisible(tab.element("Thông báo đăng nhập lỗi", AntBy.css("#error")));
    }
}
