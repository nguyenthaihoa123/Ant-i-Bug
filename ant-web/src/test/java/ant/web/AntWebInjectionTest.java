package ant.web;

import ant.assertions.AntAssert;
import ant.data.AntData;
import ant.test.AntWebTest;
import ant.wait.AntWait;
import com.microsoft.playwright.Route;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AntWebInjectionTest extends AntWebTest {
    private final StatusPage status = new StatusPage();
    private final StatusPage sameStatus = status;
    private AntWebElement previousElement;

    @BeforeEach
    void serveStatusPage() {
        web().context().page().playwrightPage().context().route("**/*", route ->
                route.fulfill(new Route.FulfillOptions().setContentType("text/html").setBody("""
                        <section id="left"><span data-testid="status">Left</span></section>
                        <section id="right"><span data-testid="status">Right</span></section>
                        """)));
    }

    @Order(1)
    @Test
    @AntData("data/login.json")
    void injectsInheritedElementsNestedComponentsAndSeparateTabs(AntWeb web) {
        AntPage mainTab = web.context().page();
        AntAssert.verifyEquals("about:blank", mainTab.playwrightPage().url());
        assertSame(status, sameStatus);

        AntAssert.verifyPresent(status.leftRoot());
        AntAssert.verifyText(status.left.details.text, "Left");
        AntAssert.verifyText(status.right.details.text, "Right");
        mainTab.playwrightPage().evaluate("() => { document.cookie = 'antSession=one'; }");
        mainTab.playwrightPage().locator("#left span").evaluate("element => { element.textContent = 'Main tab'; }");

        AntPage secondTab = web.context().newPage();
        StatusPage secondStatus = secondTab.model(StatusPage.class);
        AntAssert.verifyText(secondStatus.left.details.text, "Left");
        assertSame(mainTab, web.context().page());
        AntAssert.verifyText(status.left.details.text, "Main tab");
        previousElement = status.left.details.text;
    }

    @Order(2)
    @Test
    @AntData("data/login.json")
    void createsAnotherContextAndReinjectsTheSameTestInstance(AntWeb web) {
        AntAssert.verifyText(status.left.details.text, "Left");
        AntAssert.verifyTrue(web.context().page().playwrightPage().context().cookies().isEmpty());
        assertThrows(IllegalStateException.class, () -> AntWait.toBeVisible(previousElement));
    }

    @Order(3)
    @Test
    @AntData("data/login.json")
    void rejectsCyclesWithAFieldPath(AntWeb web) {
        var scopeCycle = assertThrows(IllegalArgumentException.class,
                () -> web.context().page(CyclicScopePage.class));
        assertTrue(scopeCycle.getMessage().contains("CyclicScopePage.root"));
        var componentCycle = assertThrows(IllegalArgumentException.class,
                () -> web.context().page(CyclicComponentPage.class));
        assertTrue(componentCycle.getMessage().contains("CyclicComponentPage.panel.nested"));
    }

    static class StatusPageBase extends AntWebPage {
        @WebElement("#left")
        private AntWebElement leftRoot;

        final AntWebElement leftRoot() {
            return leftRoot;
        }
    }

    static final class StatusPage extends StatusPageBase {
        @InjectComponent(within = "leftRoot")
        private StatusPanel left;

        @InjectComponent(within = "rightRoot")
        private StatusPanel right;

        @WebElement("#right")
        private AntWebElement rightRoot;

        @Override
        protected String entryPath() {
            return "/status";
        }
    }

    static final class StatusPanel extends AntComponent {
        @InjectComponent
        private StatusDetails details;
    }

    static final class StatusDetails extends AntComponent {
        @WebElement(value = "status", type = AntType.TEST_ID)
        private AntWebElement text;
    }

    static final class CyclicScopePage extends AntWebPage {
        @WebElement(value = "#root", within = "root")
        private AntWebElement root;
    }

    static final class CyclicComponentPage extends AntWebPage {
        @InjectComponent
        private CyclicComponent panel;
    }

    static final class CyclicComponent extends AntComponent {
        @InjectComponent
        private CyclicComponent nested;
    }
}
