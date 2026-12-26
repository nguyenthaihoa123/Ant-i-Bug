package ant.junit;

import ant.data.AntData;
import ant.data.AntMapData;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class RunnerApiTest extends ant.test.AntApiTest {
    @Tag("smoke") @AntTest @AntData("data/login-cases.json")
    void rows() {
        if (Boolean.getBoolean("ant.fixture.fail") && AntMapData.mapData("#status").equals("401")) {
            throw new AssertionError("Controlled runner failure");
        }
    }

    @Tag("slow") @Test @AntData("data/public-page.json")
    void other() {}
}
