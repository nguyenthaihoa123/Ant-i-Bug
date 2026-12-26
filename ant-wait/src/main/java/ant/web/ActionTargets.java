package ant.web;

import ant.wait.AntWaitEngine;
import ant.web.internal.PointerReadiness;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;

import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Re-evaluate ordered candidates while waiting. Never retry the actual operation here. */
record ActionTargets(Page page, Supplier<List<Locator>> branches, Duration timeout) {
    private static final String FOCUS_RULES = """
            const parent = node => node.assignedSlot || node.parentElement || node.getRootNode().host;
            const modalAncestor = field => {
              for (let node = field; node; node = parent(node)) {
                if (node.matches('dialog:modal')) return node;
              }
              return null;
            };
            const activeModal = document => {
              let active = document.activeElement;
              while (active?.shadowRoot?.activeElement) active = active.shadowRoot.activeElement;
              const focusedModal = modalAncestor(active);
              if (focusedModal) return focusedModal;

              // Focus may be cleared while a dialog still blocks its document.
              const roots = [document];
              let modal = null;
              for (const root of roots) {
                for (const node of root.querySelectorAll('*')) {
                  if (node.shadowRoot) roots.push(node.shadowRoot);
                  if (!node.matches('dialog:modal')) continue;
                  if (modal) return false; // The top modal cannot be inferred from document order.
                  modal = node;
                }
              }
              return modal;
            };
            const inert = (field, modal) => {
              if (modal !== null && modalAncestor(field) !== modal) return true;
              for (let node = field; node; node = parent(node)) {
                if (node.hasAttribute('inert')) return true;
                if (node === modal) break;
              }
              return false;
            };
            const focusable = field =>
              field.matches('button,input:not([type=hidden]),select,textarea,a[href]') ||
              (field.matches('summary:first-of-type') && field.parentElement?.matches('details')) ||
              (field.isContentEditable && !field.parentElement?.isContentEditable) ||
              /^[+-]?[0-9]+$/.test(field.getAttribute('tabindex')?.trim() || '');
            const embeddingState = view => {
              while (view !== view.top) {
                const embedding = view.frameElement;
                if (!embedding) return 'embedded';
                if (!embedding.isConnected || inert(embedding, activeModal(embedding.ownerDocument))) return 'blocked';
                view = embedding.ownerDocument.defaultView;
              }
              return 'top';
            };
            """;

    record Target(Locator locator, double millis) {}

    @FunctionalInterface
    interface Probe {
        boolean accepts(Locator locator, double millis);
    }

    ActionTargets map(Function<Locator, Locator> transform) {
        return new ActionTargets(page, () -> branches.get().stream().map(transform).toList(), timeout);
    }

    static boolean clickable(Locator locator, double millis) {
        return PointerReadiness.accepts(locator, millis, true);
    }

    static boolean enabled(Locator locator, double millis) {
        return locator.isEnabled(new Locator.IsEnabledOptions().setTimeout(millis));
    }

    static boolean matches(Locator locator, String script, Object argument, double millis) {
        return Boolean.TRUE.equals(locator.evaluate(script, argument, new Locator.EvaluateOptions().setTimeout(millis)));
    }

    static boolean editable(Locator locator, double millis) {
        return editable(locator, millis, true);
    }

    static boolean typeable(Locator locator, double millis) {
        return editable(locator, millis, false);
    }

    private static boolean editable(Locator locator, double millis, boolean followLabel) {
        return focusTarget(locator, millis, """
                const field = followLabel ? el.control || el : el;
                const eligible = !inert(field, modal) && focusable(field) &&
                  (field.isContentEditable || (!field.readOnly && (field.tagName === 'TEXTAREA' ||
                    (field.tagName === 'INPUT' &&
                    !['button','checkbox','color','file','hidden','image','radio','range','reset','submit'].includes(field.type)))));
                """, followLabel, ElementHandle::isEditable);
    }

    static boolean keyTarget(Locator locator, double millis) {
        return focusTarget(locator, millis, "const eligible = focusable(el);", null, ElementHandle::isEnabled);
    }

    private static boolean focusTarget(Locator locator, double millis, String eligibility, Object argument,
                                       Predicate<ElementHandle> checkState) {
        var budget = new AntWaitEngine(millis);
        long remaining = budget.remaining();
        if (remaining == 0) return false;
        // Use the same resolved element for the DOM, frame and native state checks.
        var element = locator.elementHandle(new Locator.ElementHandleOptions().setTimeout(remaining));
        try {
            if (budget.remaining() == 0) return false;
            var state = element.evaluate("(el, followLabel) => {" + FOCUS_RULES
                    + "const modal = activeModal(el.ownerDocument);" + eligibility + """
                    if (!el.isConnected || !eligible || inert(el, modal)) return 'blocked';
                    return embeddingState(el.ownerDocument.defaultView);
                    }
                    """, argument);
            if ("embedded".equals(state)) {
                if (budget.remaining() == 0
                        || !embeddingFramesAcceptFocus(element.ownerFrame(), locator.page().mainFrame(), budget)) return false;
            } else if (!"top".equals(state)) {
                return false;
            }
            return budget.remaining() > 0 && checkState.test(element) && budget.remaining() > 0;
        } finally {
            element.dispose();
        }
    }

    private static boolean embeddingFramesAcceptFocus(Frame frame, Frame main, AntWaitEngine budget) {
        while (frame != null && !frame.isDetached() && budget.remaining() > 0) {
            var parent = frame.parentFrame();
            if (parent == null) return frame == main;
            try {
                // Use the embedding element in its own document, including across origins.
                var embedding = frame.frameElement();
                try {
                    if (!Boolean.TRUE.equals(embedding.evaluate("el => {" + FOCUS_RULES
                            + "return el.isConnected && !inert(el, activeModal(el.ownerDocument)); }"))) return false;
                } finally {
                    embedding.dispose();
                }
            } catch (PlaywrightException failure) {
                if (frame.isDetached() || parent.isDetached()) return false;
                throw failure;
            }
            frame = parent;
        }
        return false;
    }

    static Probe checkable(String type) {
        return (locator, millis) -> {
            var budget = new AntWaitEngine(millis);
            if (!matches(locator, "(el,type) => (el.control || el).type === type", type, millis)) return false;
            long remaining = budget.remaining();
            return remaining > 0 && clickable(locator, remaining);
        };
    }

    static Probe selectable(String property, Object value) {
        return (locator, millis) -> {
            var budget = new AntWaitEngine(millis);
            if (!matches(locator, """
                (el, [property, value]) => {
                  const field = el.control || el;
                  if (field.tagName !== 'SELECT') return false;
                  const option = Array.from(field.options).find(o => o[property] === value);
                  return option && !option.matches(':disabled');
                }
                """, List.of(property, value), millis)) return false;
            long remaining = budget.remaining();
            return remaining > 0 && enabled(locator, remaining);
        };
    }

    static Probe scrollable(int dx, int dy) {
        return (locator, millis) -> matches(locator, """
                (el, [x, y]) => {
                  const style = getComputedStyle(el);
                  const maxX = el.scrollWidth - el.clientWidth;
                  const maxY = el.scrollHeight - el.clientHeight;
                  const canMove = (overflow, pos, max, delta) =>
                    !['visible','clip'].includes(overflow) && max > 0 &&
                    (delta > 0 ? pos < max : delta < 0 && pos > 0);
                  return (!x && !y) || canMove(style.overflowY, el.scrollTop, maxY, y) ||
                    canMove(style.overflowX, style.direction === 'rtl' ? el.scrollLeft + maxX : el.scrollLeft, maxX, x);
                }
                """, List.of(dx, dy), millis);
    }

    static boolean stable(Locator locator, double millis) {
        return matches(locator, """
                async el => {
                  const a = el.getBoundingClientRect();
                  await new Promise(requestAnimationFrame);
                  const b = el.getBoundingClientRect();
                  return el.isConnected && a.x === b.x && a.y === b.y && a.width === b.width && a.height === b.height;
                }
                """, null, millis);
    }
}
