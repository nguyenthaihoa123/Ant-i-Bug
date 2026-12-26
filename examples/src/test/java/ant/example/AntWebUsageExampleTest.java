package ant.example;

import ant.data.AntData;
import ant.data.AntMapData;
import ant.example.pages.LoginPage;
import ant.test.AntWebTest;
import org.junit.jupiter.api.Test;

class AntWebUsageExampleTest extends AntWebTest {
    private final LoginPage loginPage = new LoginPage();

    @Test
    @AntData("data/login.json")
    void userCanSignIn() {
        loginPage.inputEmail(AntMapData.mapData("#email"))
                .inputPassword(AntMapData.mapData("#password"))
                .submit()
                .expectSignedInAs(AntMapData.mapData("#email"));
    }
}
