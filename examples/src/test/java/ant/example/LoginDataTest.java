package ant.example;

import ant.data.AntData;
import ant.example.pages.LoginPage;
import ant.junit.AntTest;
import ant.test.AntWebTest;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;

import static ant.data.AntMapData.mapData;

class LoginDataTest extends AntWebTest {
    private final LoginPage login = new LoginPage();

    @org.junit.jupiter.api.Tag("smoke")
    @AntTest
    @AntData("data/login-cases.json")
    void verifyCredentials() {
        var submissions = new AtomicInteger();
        try (var registration = web().context().page().network().onRequest(request -> {
            if (request.method().equals("POST") && URI.create(request.url()).getPath().equals("/api/login")) {
                submissions.incrementAndGet();
            }
        })) {
            login.checkInputs()
                    .inputEmail(mapData("#account.email"))
                    .inputPassword(mapData("#account.password"))
                    .submitExpecting(Integer.parseInt(mapData("#status")));
        }
        org.junit.jupiter.api.Assertions.assertEquals(1, submissions.get());
        if ("200".equals(mapData("#status"))) login.expectSignedInAs(mapData("#account.email"));
    }
}
