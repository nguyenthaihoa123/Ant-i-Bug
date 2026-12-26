package ant.wait;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import static ant.web.internal.ElementConditions.timeoutMillis;

/** Monotonic budget shared by all candidates and polling rounds of one operation. */
public final class AntWaitEngine {
    private final long deadline;

    public AntWaitEngine(double millis) {
        if (!Double.isFinite(millis) || millis <= 0) throw new IllegalArgumentException("Expected positive timeout");
        deadline = System.nanoTime() + (long) (millis * 1_000_000);
    }

    public long remaining() {
        long nanos = deadline - System.nanoTime();
        return nanos <= 0 ? 0 : 1 + (nanos - 1) / 1_000_000;
    }

    public long slice(int candidates, long maxMillis) {
        long left = remaining();
        return left == 0 ? 0 : Math.max(1, Math.min(maxMillis, left / Math.max(1, candidates)));
    }

    public static boolean until(BooleanSupplier condition, Duration timeout, Duration interval) {
        var budget = new AntWaitEngine(timeoutMillis(timeout));
        long pause = (long) timeoutMillis(interval);
        do {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Wait interrupted");
            if (condition.getAsBoolean()) return budget.remaining() > 0;
            LockSupport.parkNanos(Math.min(pause, budget.remaining()) * 1_000_000L);
        } while (budget.remaining() > 0);
        return false;
    }
}
