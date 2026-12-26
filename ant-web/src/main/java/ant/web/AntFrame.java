package ant.web;

/** A frame scope, resolved again when the iframe is replaced. */
public final class AntFrame {
    private final WebScope scope;

    AntFrame(WebScope parent, String css) {
        scope = parent.within(AntBy.frame(css));
    }

    public AntFrame frame(String css) { return new AntFrame(scope, css); }

    public AntWebElement element(String name, AntBy selector) {
        return scope.within(selector).element(name);
    }

    public <C extends AntComponent> C component(Class<C> type) {
        C component = ModelBinder.instantiate(type, type.getSimpleName());
        component.attach(scope, type.getSimpleName());
        ModelBinder.inject(component, scope);
        return component;
    }
}
