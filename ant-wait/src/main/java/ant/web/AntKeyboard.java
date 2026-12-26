package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

public final class AntKeyboard {
    private final Page page;
    public AntKeyboard(Page page) { this.page = page; }

    public void pressKey(String key) {
        AntCore.run(Kind.ACTION, "pressKey", "page", () -> page.keyboard().press(key));
    }

    public void typeText(String text) {
        AntCore.run(Kind.ACTION, "typeText", "page", () -> page.keyboard().type(text));
    }

    public static void pressKey(AntWebElement element, String key) {
        AntCore.run(Kind.ACTION, "pressKey", element.displayName(), () -> {
            var target = element.resolveFocus("pressKey", ActionTargets::keyTarget);
            element.dispatch("pressKey", target,
                    () -> target.locator().press(key, new Locator.PressOptions().setTimeout(target.millis())));
        });
    }

    public static void typeText(AntWebElement element, String text) {
        AntCore.run(Kind.ACTION, "typeText", element.displayName(), () -> {
            var target = element.resolveFocus("typeText", ActionTargets::typeable);
            element.dispatch("typeText", target,
                    () -> target.locator().pressSequentially(text, new Locator.PressSequentiallyOptions().setTimeout(target.millis())));
        });
    }
}
