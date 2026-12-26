package ant.web;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.Set;
import java.util.List;

public final class AntBy {
    @FunctionalInterface
    private interface Resolver {
        Locator resolve(Page page, Locator root, boolean collection);
    }

    private final Resolver locator;
    private final String xpath;
    private final boolean bound;
    private final List<AntBy> choices;
    private final BiFunction<Object[], Set<Integer>, AntBy> template;

    private AntBy(BiFunction<Page, Locator, Locator> locator) {
        this.choices = List.of();
        this.template = null;
        this.locator = (page, root, collection) -> locator.apply(page, root);
        this.xpath = null;
        this.bound = false;
    }

    private AntBy(String xpath, boolean bound) {
        this.choices = List.of();
        this.template = null;
        this.xpath = xpath;
        this.bound = bound;
        this.locator = (page, root, collection) -> OrderedXPath.locate(page, root,
                renderedXPath(root != null), collection);
    }

    private String renderedXPath(boolean scoped) {
        return bound ? xpath : XPathTemplate.render(xpath, scoped, new Object[0], Set.of());
    }

    private AntBy(List<AntBy> choices, BiFunction<Object[], Set<Integer>, AntBy> template) {
        this.choices = List.copyOf(choices);
        this.template = template;
        this.bound = false;
        this.xpath = null;
        this.locator = this::locateChoices;
    }

    static AntBy ordered(List<AntBy> choices) { return new AntBy(choices, null); }
    static AntBy template(BiFunction<Object[], Set<Integer>, AntBy> binder) {
        return new AntBy(List.of(), binder);
    }

    private Locator locateChoices(Page page, Locator root, boolean collection) {
        Locator result = null;
        for (AntBy choice : choices) {
            Locator branch = choice.locate(page, root, collection);
            if (!collection) {
                branch = branch.filter(new Locator.FilterOptions().setVisible(true)).first();
                if (branch.isVisible()) return branch;
            }
            result = result == null ? branch : result.or(branch);
        }
        return collection ? result : result.first();
    }

    List<AntBy> branches(boolean scoped) {
        if (!choices.isEmpty()) return choices.stream().flatMap(c -> c.branches(scoped).stream()).toList();
        if (xpath == null || !xpath.contains("|")) return List.of(this);
        return OrderedXPath.branches(renderedXPath(scoped)).stream().map(s -> selector("xpath=" + s)).toList();
    }

    boolean parameterized() {
        return template != null || choices.stream().anyMatch(AntBy::parameterized)
                || (!bound && xpath != null && xpath.contains("{{PARAM"));
    }

    AntBy bind(boolean scoped, Object[] values, Set<Integer> used) {
        if (template != null) return template.apply(values, used);
        if (!choices.isEmpty()) return ordered(choices.stream().map(c -> c.bind(scoped, values, used)).toList());
        return parameterized() ? new AntBy(XPathTemplate.render(xpath, scoped, values, used), true) : this;
    }

    static AntBy frame(String css) {
        String selector = "css=" + required(css);
        return new AntBy((page, root) -> (root == null ? page.locator(selector) : root.locator(selector))
                .contentFrame().locator(":root"));
    }

    public static AntBy css(String selector) {
        return selector("css=" + required(selector));
    }

    public static AntBy xpath(String selector) {
        return new AntBy(required(selector), false);
    }

    private static AntBy selector(String expression) {
        return new AntBy((page, root) -> root == null ? page.locator(expression) : root.locator(expression));
    }

    public static AntBy testId(String testId) {
        required(testId);
        return new AntBy((page, root) -> root == null ? page.getByTestId(testId) : root.getByTestId(testId));
    }

    public static AntBy label(String label) {
        required(label);
        return new AntBy((page, root) -> root == null
                ? page.getByLabel(label, new Page.GetByLabelOptions().setExact(true))
                : root.getByLabel(label, new Locator.GetByLabelOptions().setExact(true)));
    }

    public static AntBy text(String text) {
        required(text);
        return new AntBy((page, root) -> root == null
                ? page.getByText(text, new Page.GetByTextOptions().setExact(true))
                : root.getByText(text, new Locator.GetByTextOptions().setExact(true)));
    }

    public static AntBy role(AriaRole role, String name) {
        Objects.requireNonNull(role, "role");
        required(name);
        return new AntBy((page, root) -> root == null
                ? page.getByRole(role, new Page.GetByRoleOptions().setName(name).setExact(true))
                : root.getByRole(role, new Locator.GetByRoleOptions().setName(name).setExact(true)));
    }

    static AntBy from(WebElement field) {
        return AntLocator.parse(field.type(), field.value());
    }

    Locator locate(Page page, Locator root, boolean collection) {
        return locator.resolve(page, root, collection);
    }

    private static String required(String selector) {
        if (selector == null || selector.isBlank()) {
            throw new IllegalArgumentException("Element selector must not be blank.");
        }
        return selector;
    }
}
