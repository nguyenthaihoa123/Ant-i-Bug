package ant.web;

public final class AntWeb {
    private final AntWebContext context;

    AntWeb(AntWebContext context) {
        this.context = context;
    }

    public AntWebContext context() {
        return context;
    }

    public AntWebElement initAntWebElement(String name, AntBy selector) {
        return context.page().element(name, selector);
    }
}
