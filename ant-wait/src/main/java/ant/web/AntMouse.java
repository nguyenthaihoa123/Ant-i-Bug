package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import ant.web.internal.PointerReadiness;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.MouseButton;

public final class AntMouse {
    private final Page page;
    public AntMouse(Page page) { this.page = page; }

    public void moveTo(double x, double y) {
        AntCore.run(Kind.ACTION, "moveMouse", "page", () -> page.mouse().move(x, y));
    }

    public void wheel(double x, double y) {
        AntCore.run(Kind.ACTION, "wheel", "page", () -> page.mouse().wheel(x, y));
    }

    private static boolean hoverable(Locator locator, double millis) {
        return PointerReadiness.accepts(locator, millis, false);
    }

    public static void hoverElement(AntWebElement element) {
        AntCore.run(Kind.ACTION, "hoverElement", element.displayName(), () -> {
            var target = element.resolve("hoverElement", null, AntMouse::hoverable);
            var options = new Locator.HoverOptions();
            if (target.millis() > 0) options.setTimeout(target.millis());
            element.dispatch("hoverElement", target, () -> target.locator().hover(options));
        });
    }

    public static void doubleClickElement(AntWebElement element) {
        AntCore.run(Kind.ACTION, "doubleClickElement", element.displayName(), () -> {
            var target = element.resolve("doubleClickElement", null, ActionTargets::clickable);
            var options = new Locator.DblclickOptions();
            if (target.millis() > 0) options.setTimeout(target.millis());
            element.dispatch("doubleClickElement", target, () -> target.locator().dblclick(options));
        });
    }

    public static void rightClickElement(AntWebElement element) {
        AntCore.run(Kind.ACTION, "rightClickElement", element.displayName(), () -> {
            var target = element.resolve("rightClickElement", null, ActionTargets::clickable);
            var options = new Locator.ClickOptions().setButton(MouseButton.RIGHT);
            if (target.millis() > 0) options.setTimeout(target.millis());
            element.dispatch("rightClickElement", target, () -> target.locator().click(options));
        });
    }

    public static void dragAndDrop(AntWebElement source, AntWebElement destination) {
        AntCore.run(Kind.ACTION, "dragAndDrop", source.displayName(), () -> {
            var from = source.resolve("dragSource", null, (l, ms) -> PointerReadiness.accepts(l, ms, true));
            var to = destination.resolve("dropTarget", from.millis() > 0 ? from.millis() : null,
                    (l, ms) -> PointerReadiness.accepts(l, ms, true));
            var options = new Locator.DragToOptions();
            if (to.millis() > 0) options.setTimeout(to.millis());
            source.dispatch("dragAndDrop", to, () -> from.locator().dragTo(to.locator(), options));
        });
    }
}
