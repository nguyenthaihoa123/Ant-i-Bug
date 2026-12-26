package ant.test;

import ant.web.AntWeb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

@ant.junit.AntWebTest
public abstract class AntWebTest {
    private AntWeb activeWeb;

    @BeforeEach
    final void attachAntWeb(AntWeb web) {
        activeWeb = web;
    }

    protected final AntWeb web() {
        if (activeWeb == null) {
            throw new IllegalStateException("The Ant Web session is available during a test case.");
        }
        return activeWeb;
    }

    @AfterEach
    final void releaseAntWeb() {
        activeWeb = null;
    }
}
