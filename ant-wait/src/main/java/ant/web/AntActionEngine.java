package ant.web;

import ant.core.AntCore;
import ant.wait.AntWaitEngine;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.TimeoutError;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Resolve first and dispatch the real action only once, outside the probe loop. */
final class AntActionEngine {
    private AntActionEngine() {}

    static ActionTargets.Target resolve(ActionTargets targets, String name, String action,
                                        double timeoutMillis, ActionTargets.Probe probe) {
        var budget = new AntWaitEngine(timeoutMillis);
        List<String> diagnostics = List.of();
        List<String> lastRound = List.of();
        long lookupNanos = 0;
        long readinessNanos = 0;
        String phase = "lookup";
        boolean lookupExpired = false;
        search: while (budget.remaining() > 0) {
            List<Locator> paths = targets.branches().get();
            diagnostics = new ArrayList<>();
            for (int i = 0; i < paths.size(); i++) {
                if (budget.remaining() <= 0) break search;
                Locator branch = paths.get(i);
                Locator visible = branch.filter(new Locator.FilterOptions().setVisible(true));
                String prefix = "#" + (i + 1) + " ";
                phase = "lookup";
                long start = System.nanoTime();
                int count = visible.count();
                lookupNanos += System.nanoTime() - start;
                if (budget.remaining() == 0) {
                    diagnostics.add(prefix + "LOOKUP_DEADLINE");
                    lookupExpired = true;
                    break search;
                }

                if (count == 0) {
                    start = System.nanoTime();
                    int attached = branch.count();
                    lookupNanos += System.nanoTime() - start;
                    if (budget.remaining() == 0) {
                        diagnostics.add(prefix + "LOOKUP_DEADLINE");
                        lookupExpired = true;
                        break search;
                    }
                    diagnostics.add(prefix + (attached == 0 ? "NOT_FOUND" : "HIDDEN"));
                    continue;
                }
                for (int j = 0; j < count; j++) {
                    Locator candidate = visible.nth(j);
                    // Reserve time for other candidates and the eventual dispatch.
                    int slots = Math.max(4, paths.size() - i + count - j);
                    String match = count == 1 ? prefix : prefix + "match=" + (j + 1) + " ";
                    if (budget.remaining() == 0) break search;
                    phase = "readiness";
                    start = System.nanoTime();
                    try {
                        if (!probeCandidate(candidate, probe, budget, slots)) {
                            long check = budget.slice(1, 25);
                            if (check == 0) {
                                diagnostics.add(match + "READINESS_DEADLINE");
                                break search;
                            }
                            boolean enabled = candidate.isEnabled(new Locator.IsEnabledOptions().setTimeout(check));
                            diagnostics.add(match + (enabled ? "UNSUITABLE" : "DISABLED"));
                            continue;
                        }
                    } catch (TimeoutError inconclusive) {
                        diagnostics.add(match + "PROBE_TIMEOUT");
                        continue;
                    } finally {
                        readinessNanos += System.nanoTime() - start;
                    }
                    if (budget.remaining() == 0) break search;
                    boolean fallback = i > 0 || j > 0;
                    diagnostics.add(match + "SELECTED fallback=" + fallback);
                    AntLocatorStats.record(true, fallback);
                    AntCore.locatorEvent(action, name, String.join(", ", diagnostics)
                            + timings("selected", lookupNanos, readinessNanos, budget.remaining()), true);
                    long remaining = budget.remaining();
                    if (remaining == 0) {
                        throw new AntLocatorTimeoutException(action, name, timeoutMillis, "Expired before dispatch");
                    }
                    return new ActionTargets.Target(candidate, remaining);
                }
            }
            lastRound = diagnostics;
            long pause = Math.min(30, budget.remaining());
            if (pause > 0) targets.page().waitForTimeout(pause);
        }
        if (!lookupExpired && lastRound.size() > diagnostics.size()) diagnostics = lastRound;
        String reason = diagnostics.isEmpty() ? "No matching parent" : String.join(", ", diagnostics);
        reason += timings(phase, lookupNanos, readinessNanos, budget.remaining());
        AntLocatorStats.record(false, false);
        AntCore.locatorEvent(action, name, reason, false);
        throw new AntLocatorTimeoutException(action, name, timeoutMillis, reason);
    }

    private static String timings(String phase, long lookupNanos, long readinessNanos, long remaining) {
        return " phase=" + phase + " lookupMs=" + TimeUnit.NANOSECONDS.toMillis(lookupNanos)
                + " readinessMs=" + TimeUnit.NANOSECONDS.toMillis(readinessNanos) + " remainingMs=" + remaining;
    }

    private static boolean probeCandidate(Locator candidate, ActionTargets.Probe probe, AntWaitEngine budget, int slots) {
        long slice = budget.slice(slots, 200);
        if (slice == 0) return false;
        var probeBudget = new AntWaitEngine(slice);
        try {
            if (probe.accepts(candidate, slice)) return true;
            if (probeBudget.remaining() > 0) return false;
        } catch (TimeoutError inconclusive) {
            // Like a probe that uses its entire slice, a driver timeout leaves eligibility inconclusive.
        }
        long retrySlice = budget.slice(slots, Long.MAX_VALUE);
        return retrySlice > 0 && probe.accepts(candidate, retrySlice);
    }
}
