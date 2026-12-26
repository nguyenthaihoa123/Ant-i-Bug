package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

public final class AntJavaScript {
    private final Page page;
    public AntJavaScript(Page page) { this.page = page; }

    public Object execute(String expression) { return execute(expression, null); }
    public Object execute(String expression, Object argument) {
        return AntCore.measure(Kind.ACTION, "executeScript", "page", () -> page.evaluate(expression, argument));
    }

    public static Object executeOn(AntWebElement element, String expression, Object argument) {
        return AntCore.measure(Kind.ACTION, "executeScript", element.displayName(), () -> {
            var target = element.resolve("executeScript", null, (l, ms) ->
                    l.isEnabled(new Locator.IsEnabledOptions().setTimeout(ms)) && ActionTargets.stable(l, ms));
            var options = new Locator.EvaluateOptions();
            if (target.millis() > 0) options.setTimeout(target.millis());
            return target.locator().evaluate(expression, argument, options);
        });
    }
}
