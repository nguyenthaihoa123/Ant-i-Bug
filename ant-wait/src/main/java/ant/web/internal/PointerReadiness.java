package ant.web.internal;

import ant.wait.AntWaitEngine;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.PlaywrightException;
import java.util.List;

/** Checks geometry and hit targets without sending mouse or keyboard events. */
public final class PointerReadiness {
    private static final String HIT_TEST = """
            const view = el.ownerDocument.defaultView;
            const containsPoint = (x, y) => {
              let hit = el.ownerDocument.elementFromPoint(x, y);
              while (hit?.shadowRoot) {
                const inner = hit.shadowRoot.elementFromPoint(x, y);
                if (!inner || inner === hit) break;
                hit = inner;
              }
              for (; hit; hit = hit.assignedSlot || hit.parentElement || hit.getRootNode().host) {
                if (hit === el) return true;
              }
              return false;
            };
            """;

    private static final String ELEMENT_POINT = "(el, remaining) => {" + HIT_TEST + """
            if (!el.isConnected || !view || view.getComputedStyle(el).visibility !== 'visible') return null;
            const sample = () => {
              for (const rect of el.getClientRects()) {
                const left = Math.max(0, rect.left);
                const top = Math.max(0, rect.top);
                const right = Math.min(view.innerWidth, rect.right);
                const bottom = Math.min(view.innerHeight, rect.bottom);
                if (right <= left || bottom <= top || (right - left) * (bottom - top) <= 1) continue;
                const x = (left + right) / 2;
                const y = (top + bottom) / 2;
                return containsPoint(x, y) ? [x, y, view === view.top, rect.x, rect.y, rect.width, rect.height] : [];
              }
              return [];
            };
            const before = sample();
            if (!before.length || !remaining) return before;
            return new Promise(resolve => {
              const frame = view.requestAnimationFrame(() => {
                view.clearTimeout(timer);
                const after = sample();
                resolve(after.length === before.length && before.every((value, i) => value === after[i]) ? after : null);
              });
              const timer = view.setTimeout(() => {
                view.cancelAnimationFrame(frame);
                resolve(null);
              }, remaining);
            });
            }
            """;

    private static final String FRAME_POINT = "(el, [childX, childY]) => {" + HIT_TEST + """
            if (!el.offsetWidth || !el.offsetHeight) return null;
            const rect = el.getBoundingClientRect();
            const style = view.getComputedStyle(el);
            const x = rect.left + (el.clientLeft + parseFloat(style.paddingLeft) + childX) * rect.width / el.offsetWidth;
            const y = rect.top + (el.clientTop + parseFloat(style.paddingTop) + childY) * rect.height / el.offsetHeight;
            return containsPoint(x, y) ? [x, y] : null;
            }
            """;

    private PointerReadiness() {}

    public static boolean accepts(Locator locator, double millis, boolean requireEnabled) {
        var budget = new AntWaitEngine(millis);
        long remaining = budget.remaining();
        if (remaining == 0) return false;
        var element = locator.elementHandle(new Locator.ElementHandleOptions().setTimeout(remaining));
        try {
            if (budget.remaining() == 0 || (requireEnabled && !element.isEnabled())) return false;
            remaining = budget.remaining();
            if (remaining == 0) return false;
            var point = point(element, remaining);
            if (point == null) return false;
            if (point.isEmpty()) {
                // Scrolling checks stability and may expose a clipped candidate.
                remaining = budget.remaining();
                if (remaining == 0) return false;
                element.scrollIntoViewIfNeeded(new ElementHandle.ScrollIntoViewIfNeededOptions().setTimeout(remaining));
                if (budget.remaining() == 0) return false;
                point = point(element, 0);
            }
            remaining = budget.remaining();
            if (point == null || point.isEmpty() || remaining == 0) return false;
            if (Boolean.TRUE.equals(point.get(2))) return true;
            var frame = element.ownerFrame();
            if (frame == null) return false;
            // Playwright can find each embedding element even across an origin boundary.
            while (frame.parentFrame() != null) {
                if (budget.remaining() == 0 || frame.isDetached()) return false;
                try {
                    var embedding = frame.frameElement();
                    try {
                        var parentPoint = (List<?>) embedding.evaluate(FRAME_POINT, point);
                        if (parentPoint == null) {
                            remaining = budget.remaining();
                            if (remaining == 0) return false;
                            embedding.scrollIntoViewIfNeeded(
                                    new ElementHandle.ScrollIntoViewIfNeededOptions().setTimeout(remaining));
                            if (budget.remaining() == 0) return false;
                            parentPoint = (List<?>) embedding.evaluate(FRAME_POINT, point);
                        }
                        point = parentPoint;
                    } finally {
                        embedding.dispose();
                    }
                } catch (PlaywrightException failure) {
                    if (frame.isDetached()) return false;
                    throw failure;
                }
                if (point == null) return false;
                frame = frame.parentFrame();
                if (frame == null) return false;
            }
            return budget.remaining() > 0;
        } catch (PlaywrightException failure) {
            // No real input has been sent and a detached candidate can be resolved again.
            if (failure.getMessage().contains("Element is not attached to the DOM")) return false;
            throw failure;
        } finally {
            element.dispose();
        }
    }

    private static List<?> point(ElementHandle element, long stabilityMillis) {
        return (List<?>) element.evaluate(ELEMENT_POINT, (double) stabilityMillis);
    }
}
