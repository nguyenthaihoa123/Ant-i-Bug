package ant.web;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

record WebScope(Supplier<AntPage> page, Duration assertionTimeout, List<AntBy> selectors) {
    WebScope(Supplier<AntPage> page, Duration assertionTimeout) {
        this(page, assertionTimeout, List.of());
    }

    WebScope within(AntBy selector) {
        var chain = new ArrayList<>(selectors);
        chain.add(Objects.requireNonNull(selector, "selector"));
        return new WebScope(page, assertionTimeout, List.copyOf(chain));
    }

    AntWebElement element(String name) {
        return element(name, false);
    }

    AntWebElement element(String name, boolean collection) {
        if (selectors.stream().anyMatch(AntBy::parameterized)) {
            return AntWebElement.template(name, assertionTimeout, values -> {
                var used = new java.util.HashSet<Integer>();
                var bound = new ArrayList<AntBy>();
                for (var selector : selectors) {
                    bound.add(selector.bind(!bound.isEmpty(), values, used));
                }
                for (int i = 1; i <= values.length; i++) {
                    if (!used.contains(i)) throw new IllegalArgumentException("Unused XPath parameter " + i + " for " + name);
                }
                return new WebScope(page, assertionTimeout, List.copyOf(bound)).element(name, collection);
            });
        }
        Objects.requireNonNull(name, "name");
        boolean ordered = !collection && java.util.stream.IntStream.range(0, selectors.size())
                .anyMatch(i -> selectors.get(i).branches(i > 0).size() > 1);
        return AntWebElement.deferred(name, () -> locator(collection), assertionTimeout,
                ordered ? this::actionTargets : null);
    }

    private ActionTargets actionTargets() {
        AntPage tab = page.get();
        Page browser = tab.playwrightPage();
        return new ActionTargets(browser, () -> {
            List<Locator> targets = new ArrayList<>();
            expand(browser, null, 0, targets);
            return targets;
        }, tab.actionTimeout());
    }

    private void expand(Page browser, Locator root, int index, List<Locator> targets) {
        AntBy selector = selectors.get(index);
        List<AntBy> paths = selector.branches(root != null);
        for (AntBy path : paths) {
            Locator branch = path.locate(browser, root, false);
            if (index == selectors.size() - 1) targets.add(branch);
            else if (paths.size() == 1) expand(browser, branch, index + 1, targets);
            else {
                // Keep hidden parents for attached/detached checks. Actions filter at the leaf.
                int count = branch.count();
                for (int i = 0; i < count; i++) expand(browser, branch.nth(i), index + 1, targets);
            }
        }
    }

    private Locator locator(boolean collection) {
        Page playwrightPage = page.get().playwrightPage();
        return selectors.getLast().locate(playwrightPage, parent(playwrightPage), collection);
    }

    private Locator parent(Page playwrightPage) {
        Locator root = null;
        for (int i = 0; i < selectors.size() - 1; i++) {
            root = selectors.get(i).locate(playwrightPage, root, false);
        }
        return root;
    }
}
