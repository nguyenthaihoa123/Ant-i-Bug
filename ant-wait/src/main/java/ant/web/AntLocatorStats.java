package ant.web;

import ant.core.AntCore;

/** Per-invocation ordered resolutions, including trial waits. Counts selections, not dispatches. */
public record AntLocatorStats(long primary, long fallbacks, long timeouts) {
    private static final class Counts {
        long primary, fallbacks, timeouts;
    }

    public static AntLocatorStats current() {
        var counts = AntCore.service(Counts.class, Counts::new);
        return new AntLocatorStats(counts.primary, counts.fallbacks, counts.timeouts);
    }

    static void record(boolean selected, boolean fallback) {
        Counts counts;
        try {
            counts = AntCore.service(Counts.class, Counts::new);
        } catch (IllegalStateException outsideScope) {
            return; // Standalone Playwright sessions have no invocation statistics.
        }
        if (!selected) counts.timeouts++;
        else if (fallback) counts.fallbacks++;
        else counts.primary++;
    }
}
