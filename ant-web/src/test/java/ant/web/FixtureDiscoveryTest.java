package ant.web;

import ant.assertions.AntAssert;
import ant.data.AntData;
import ant.data.AntMapData;
import ant.test.AntWebTest;
import com.microsoft.playwright.Route;
import org.junit.jupiter.api.Test;

class FixtureDiscoveryTest extends AntWebTest {
    @Test
    @AntData("data/public-page.json")
    void loadsBothConcreteFixturesWithoutRegistration() {
        AntPage tab = web().context().newPage();

        tab.open(ProbeFixture.URL);
        AntAssert.verifyText(tab.element("Probe heading", AntBy.css("h1")), "Auto-discovered fixture");

        tab.open("https://ant-login.test/login");
        AntAssert.verifyText(tab.element("Login heading", AntBy.css("form h1")), AntMapData.mapData("#heading"));
    }

    static final class ProbeFixture implements AntWebFixture {
        private static final String URL = "https://ant-fixture-probe.test/check";

        @Override
        public void install(AntWebContext context) {
            context.playwrightContext().route(URL, route -> route.fulfill(new Route.FulfillOptions()
                    .setContentType("text/html").setBody("<h1>Auto-discovered fixture</h1>")));
        }
    }
}
