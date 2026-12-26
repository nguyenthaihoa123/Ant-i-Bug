package ant.example;

import ant.data.AntData;
import ant.data.AntMapData;
import ant.example.pages.LoginPage;
import ant.junit.AntSession;
import ant.junit.AntTest;
import ant.test.AntWebTest;

import static org.junit.jupiter.api.Assertions.assertNull;

@AntSession("demo")
class SessionExampleTest extends AntWebTest {
    private final LoginPage login = new LoginPage();

    @AntTest @AntData("data/login.json")
    void seesAccount() {
        login.expectSignedInAs(AntMapData.mapData("#email"));
        var page = web().context().page().playwrightPage();
        assertNull(page.evaluate("localStorage.getItem('case')"));
        page.evaluate("localStorage.setItem('case', 'first')");
    }

    @AntTest @AntData("data/login.json")
    void independentStorage() {
        login.expectSignedInAs(AntMapData.mapData("#email"));
        var page = web().context().page().playwrightPage();
        assertNull(page.evaluate("localStorage.getItem('case')"));
        page.evaluate("localStorage.clear()");
    }
}
