package ant.web;

import com.microsoft.playwright.BrowserContext;

public final class AntWebContext {
    private final AntWebSession session;
    private final AntPage mainTab;
    private AntPage active;

    AntWebContext(AntWebSession session, AntPage mainTab) {
        this.session = session;
        this.mainTab = mainTab;
        this.active = mainTab;
    }

    public AntPage page() {
        session.requireOpen();
        if (active.isClosed()) active = mainTab.isClosed() ? windows().stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("All Ant Web windows are closed")) : mainTab;
        return active;
    }

    public java.util.List<AntPage> windows() {
        return playwrightContext().pages().stream().filter(p -> !p.isClosed())
                .map(p -> new AntPage(p, session)).toList();
    }

    public AntPage switchToWindow(int index) {
        return activate(windows().get(index));
    }

    public AntPage switchToWindow(String title) {
        var matches = windows().stream().filter(tab -> tab.title().equals(title)).toList();
        if (matches.size() != 1) throw new IllegalArgumentException("Expected one window titled " + title);
        return activate(matches.getFirst());
    }

    public AntPage switchToMainWindow() { return activate(mainTab); }

    private AntPage activate(AntPage tab) {
        tab.playwrightPage().bringToFront();
        active = tab;
        return active;
    }

    public AntPage waitForWindow(Runnable trigger) {
        var options = new BrowserContext.WaitForPageOptions().setTimeout(session.config().assertionTimeout().toMillis());
        return new AntPage(playwrightContext().waitForPage(options, trigger), session);
    }

    public <P extends AntWebPage> P page(Class<P> type) {
        return page().model(type);
    }

    public AntCookieBridge cookies(String origin, String... names) {
        return new AntCookieBridge(this, origin, names);
    }

    /** Compare the masked viewport to a fixed PNG. Tolerance is a fraction of differing pixels. */
    public void verifyVisual(java.nio.file.Path baseline, double tolerance) {
        session.verifyVisual(baseline, tolerance);
    }

    public AntPage newPage() {
        return session.newPage();
    }

    public BrowserContext playwrightContext() {
        return session.playwrightContext();
    }
}
