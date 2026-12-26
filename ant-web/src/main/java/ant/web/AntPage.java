package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import ant.wait.AntPageWait;
import ant.wait.AntWait;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Dialog;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicReference;

import java.net.URI;
import java.util.Objects;

public final class AntPage {
    private final Page page;
    private final AntWebSession session;

    AntPage(Page page, AntWebSession session) {
        this.page = page;
        this.session = session;
    }

    public void open(String urlOrPath) {
        Page tab = playwrightPage();
        URI target = URI.create(Objects.requireNonNull(urlOrPath, "urlOrPath"));
        if (!target.isAbsolute() && session.config().baseUrl().isBlank()) {
            throw new IllegalStateException("Set ant.baseUrl in ant.properties, a JVM property, or ANT_BASE_URL before opening "
                    + urlOrPath);
        }
        AntCore.run(Kind.ACTION, "navigate", "page", () -> tab.navigate(urlOrPath));
    }

    public AntNetwork network() { return new AntNetwork(this); }
    public AntStorage storage() { return new AntStorage(this); }
    public AntDownload download(Runnable trigger) { return new AntDownload(this, trigger); }
    public AntDownload download(AntWebElement button) { return download(button::clickElement); }
    public AntJavaScript javaScript() { return new AntJavaScript(playwrightPage()); }
    public AntKeyboard keyboard() { return new AntKeyboard(playwrightPage()); }
    public AntMouse mouse() { return new AntMouse(playwrightPage()); }
    public AntUpload upload() { return new AntUpload(playwrightPage(), session.config().assertionTimeout()); }

    public AntFrame frame(String css) {
        return new AntFrame(scope(), css);
    }

    public String title() { return playwrightPage().title(); }
    public String url() { return playwrightPage().url(); }
    public void close() { playwrightPage().close(); }
    public boolean isClosed() { session.requireOpen(); return page.isClosed(); }

    public AntPage popup(Runnable trigger) {
        return new AntPage(waitUntil().forPopup(trigger), session);
    }

    public String acceptAlert(Runnable trigger) { return dialog(trigger, true, null); }
    public String dismissAlert(Runnable trigger) { return dialog(trigger, false, null); }
    public String answerPrompt(String value, Runnable trigger) {
        return dialog(trigger, true, Objects.requireNonNull(value));
    }

    private String dialog(Runnable trigger, boolean accept, String answer) {
        Page tab = playwrightPage();
        String operation = answer != null ? "answerPrompt" : accept ? "acceptAlert" : "dismissAlert";
        return AntCore.measure(Kind.ACTION, operation, "page", () -> {
            var message = new AtomicReference<String>();
            Consumer<Dialog> listener = dialog -> {
                if (!message.compareAndSet(null, dialog.message()) || !accept) dialog.dismiss();
                else if (answer == null) dialog.accept();
                else dialog.accept(answer);
            };
            tab.onDialog(listener);
            try {
                trigger.run();
                tab.waitForCondition(() -> message.get() != null,
                        new Page.WaitForConditionOptions().setTimeout(session.config().assertionTimeout().toMillis()));
                return message.get();
            } finally {
                tab.offDialog(listener);
            }
        });
    }

    public AntWebElement element(String name, AntBy selector) {
        return scope().within(selector).element(name);
    }

    public AntComponent component(String name, AntBy selector) {
        return AntComponent.scoped(scope().within(selector), Objects.requireNonNull(name, "name"));
    }

    public <P extends AntWebPage> P model(Class<P> type) {
        requireOpen();
        P model = ModelBinder.instantiate(type, type.getSimpleName());
        session.bind(model, this);
        return model;
    }

    public AntPageWait waitUntil() {
        return AntWait.forPage(playwrightPage()).withTimeout(session.config().assertionTimeout());
    }

    public Page playwrightPage() {
        requireOpen();
        return page;
    }

    void requireOpen() {
        session.requireOpen();
        if (page.isClosed()) {
            throw new IllegalStateException("The Ant Web tab has already closed.");
        }
    }

    java.time.Duration actionTimeout() {
        return session.config().actionTimeout();
    }

    private WebScope scope() {
        return new WebScope(() -> this, session.config().assertionTimeout());
    }
}
