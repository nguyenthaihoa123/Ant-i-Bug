package ant.wait;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;

import com.microsoft.playwright.Download;
import com.microsoft.playwright.FileChooser;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.assertions.PageAssertions;
import com.microsoft.playwright.options.LoadState;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static ant.web.internal.ElementConditions.timeoutMillis;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

public final class AntPageWait {
    private final Page page;
    private final double timeoutMillis;

    AntPageWait(Page page, double timeoutMillis) {
        this.page = Objects.requireNonNull(page, "page");
        this.timeoutMillis = timeoutMillis;
    }

    public AntPageWait withTimeout(Duration timeout) {
        return new AntPageWait(page, timeoutMillis(timeout));
    }

    public void toHaveUrl(String expected) {
        AntCore.run(Kind.WAIT, "toHaveUrl", "page", () -> assertThat(page).hasURL(expected, new PageAssertions.HasURLOptions().setTimeout(timeoutMillis)));
    }

    public void toHaveUrl(Pattern expected) {
        AntCore.run(Kind.WAIT, "toHaveUrl", "page", () -> assertThat(page).hasURL(expected, new PageAssertions.HasURLOptions().setTimeout(timeoutMillis)));
    }

    public void toHaveTitle(String expected) {
        AntCore.run(Kind.WAIT, "toHaveTitle", "page", () -> assertThat(page).hasTitle(expected, new PageAssertions.HasTitleOptions().setTimeout(timeoutMillis)));
    }

    public void toHaveTitle(Pattern expected) {
        AntCore.run(Kind.WAIT, "toHaveTitle", "page", () -> assertThat(page).hasTitle(expected, new PageAssertions.HasTitleOptions().setTimeout(timeoutMillis)));
    }

    public void toReachLoadState(LoadState state) {
        AntCore.run(Kind.WAIT, "toReachLoadState", "page", () -> page.waitForLoadState(state, new Page.WaitForLoadStateOptions().setTimeout(timeoutMillis)));
    }

    public void untilJavaScript(String expression) {
        untilJavaScript(expression, null);
    }

    public void untilJavaScript(String expression, Object argument) {
        AntCore.run(Kind.WAIT, "untilJavaScript", "page", () -> page.waitForFunction(expression, argument, new Page.WaitForFunctionOptions().setTimeout(timeoutMillis)).dispose());
    }

    public Request forRequest(Predicate<Request> predicate, Runnable trigger) {
        return AntCore.measure(Kind.WAIT, "forRequest", "page", () -> page.waitForRequest(predicate, new Page.WaitForRequestOptions().setTimeout(timeoutMillis), trigger));
    }

    public Response forResponse(Predicate<Response> predicate, Runnable trigger) {
        return AntCore.measure(Kind.WAIT, "forResponse", "page phase=response budgetMs=" + (long) timeoutMillis,
                () -> page.waitForResponse(predicate, new Page.WaitForResponseOptions().setTimeout(timeoutMillis), trigger));
    }

    public Page forPopup(Runnable trigger) {
        return AntCore.measure(Kind.WAIT, "forPopup", "page", () -> page.waitForPopup(new Page.WaitForPopupOptions().setTimeout(timeoutMillis), trigger));
    }

    public Download forDownload(Runnable trigger) {
        return AntCore.measure(Kind.WAIT, "forDownload", "page", () -> page.waitForDownload(new Page.WaitForDownloadOptions().setTimeout(timeoutMillis), trigger));
    }

    public FileChooser forFileChooser(Runnable trigger) {
        return AntCore.measure(Kind.WAIT, "forFileChooser", "page", () -> page.waitForFileChooser(new Page.WaitForFileChooserOptions().setTimeout(timeoutMillis), trigger));
    }

    public AntPageWait scrollBy(int deltaX, int deltaY) {
        AntCore.run(Kind.WAIT, "scrollBy", "page", () -> page.evaluate("([x, y]) => window.scrollBy({left: x, top: y, behavior: 'instant'})", List.of(deltaX, deltaY)));
        return this;
    }

    public AntPageWait scrollTo(int x, int y) {
        AntCore.run(Kind.WAIT, "scrollTo", "page", () -> page.evaluate("([x, y]) => window.scrollTo({left: x, top: y, behavior: 'instant'})", List.of(x, y)));
        return this;
    }

    public AntPageWait scrollToBottom() {
        AntCore.run(Kind.WAIT, "scrollToBottom", "page", () -> page.evaluate("""
                () => {
                    const scrollingElement = document.scrollingElement ?? document.documentElement;
                    window.scrollTo({top: scrollingElement.scrollHeight, behavior: 'instant'});
                }
                """));
        return this;
    }
}
