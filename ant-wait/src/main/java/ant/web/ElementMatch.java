package ant.web;

import ant.web.internal.ElementConditions;
import ant.wait.AntWaitEngine;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.opentest4j.AssertionFailedError;

/** Shared selection rules for AntWait and AntAssert, including soft assertions. */
public enum ElementMatch {
    ANY, EDITABLE, CHECKABLE, VALUE, VISIBLE, HIDDEN, ATTACHED, DETACHED, COUNT, EMPTY,
    // Pointer readiness and scroll operations have their own actionability checks.
    ACTION;

    @FunctionalInterface
    public interface Operation {
        void run(Locator locator, double millis);
    }

    public static ElementMatch state(WaitForSelectorState state) {
        return switch (state) {
            case ATTACHED -> ATTACHED;
            case DETACHED -> DETACHED;
            case VISIBLE -> VISIBLE;
            case HIDDEN -> HIDDEN;
        };
    }

    public static ElementMatch count(int expected) {
        return expected == 0 ? EMPTY : COUNT;
    }

    public void verify(AntWebElement element, Locator original, double millis, Operation operation) {
        ActionTargets targets = this == ACTION ? null : element.alternativeTargets();
        if (targets == null) {
            operation.run(original, millis);
            return;
        }
        var deadline = new AntWaitEngine(millis);
        AssertionFailedError mismatch = null;
        search: do {
            var paths = targets.branches().get();
            if (this == VISIBLE || this == ATTACHED || this == HIDDEN || this == DETACHED || this == EMPTY) {
                boolean any = false;
                for (Locator branch : paths) {
                    Locator candidates = this == VISIBLE || this == HIDDEN ? visible(branch) : branch;
                    if (candidates.count() > 0) {
                        any = true;
                        break;
                    }
                }
                if (any == (this == VISIBLE || this == ATTACHED)) return;
                pause(targets, deadline);
                continue;
            }
            for (int i = 0; i < paths.size(); i++) {
                if (deadline.remaining() <= 0) break search;
                Locator branch = paths.get(i);
                Locator candidates = this == COUNT ? branch : visible(branch);
                int size = this == COUNT ? 1 : candidates.count();
                for (int j = 0; j < size; j++) {
                    long left = deadline.remaining();
                    if (left <= 0) break search;
                    double slice = Math.max(1, Math.min(40, left / (paths.size() - i + size - j)));
                    Locator candidate = this == COUNT ? candidates : candidates.nth(j);
                    try {
                        if (!applicable(candidate, slice)) continue;
                        operation.run(candidate, slice);
                        return;
                    } catch (TimeoutError transientFailure) {
                        // A candidate may detach while the DOM is changing.
                    } catch (AssertionFailedError failure) {
                        if (!ElementConditions.isConditionFailure(failure)) throw failure;
                        mismatch = failure;
                    }
                }
            }
            pause(targets, deadline);
        } while (deadline.remaining() > 0);
        if (mismatch != null) throw mismatch;
        throw new TimeoutError("Locator alternatives did not satisfy " + this + " within " + millis + " ms");
    }

    private static void pause(ActionTargets targets, AntWaitEngine deadline) {
        long pause = Math.min(20, deadline.remaining());
        if (pause > 0) targets.page().waitForTimeout(pause);
    }

    private static Locator visible(Locator branch) {
        return branch.filter(new Locator.FilterOptions().setVisible(true));
    }

    private boolean applicable(Locator locator, double slice) {
        String selector = switch (this) {
            case VALUE -> "input, textarea, select";
            case CHECKABLE -> "input[type=checkbox], input[type=radio], [aria-checked], [aria-pressed]";
            case EDITABLE -> "input, textarea, select, [contenteditable], [aria-readonly]";
            default -> null;
        };
        return selector == null || ActionTargets.matches(locator,
                "(el, selector) => (el.control || el).matches(selector)", selector, slice);
    }
}
