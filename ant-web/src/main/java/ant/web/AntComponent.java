package ant.web;

public abstract class AntComponent {
    private WebScope scope;
    private String name;

    protected AntComponent() {
    }

    public final AntWebElement element(String name, AntBy selector) {
        return scope().within(selector).element(this.name + "." + name);
    }

    public final AntComponent component(String name, AntBy selector) {
        return scoped(scope().within(selector), this.name + "." + name);
    }

    final void attach(WebScope scope, String name) {
        this.scope = scope;
        this.name = name;
    }

    static AntComponent scoped(WebScope scope, String name) {
        AntComponent component = new AntComponent() { };
        component.attach(scope, name);
        return component;
    }

    private WebScope scope() {
        if (scope == null) {
            throw new IllegalStateException("Component " + getClass().getSimpleName() + " has no Ant Web session.");
        }
        return scope;
    }
}
