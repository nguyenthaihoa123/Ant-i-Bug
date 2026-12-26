package ant.event;

import java.time.Duration;
import java.time.Instant;

/** Metadata only. No input values, selectors or exception messages. */
public record AntEvent(Instant timestamp, String test, Kind kind, String action, String target,
                       Status status, Duration duration, String errorType, java.util.List<String> steps) {
    public AntEvent {
        test = AntMask.redact(test);
        action = AntMask.redact(action);
        target = AntMask.redact(target);
        errorType = AntMask.redact(errorType);
        steps = steps.stream().map(AntMask::redact).toList();
    }

    public AntEvent(Instant timestamp, String test, Kind kind, String action, String target,
                    Status status, Duration duration, String errorType) {
        this(timestamp, test, kind, action, target, status, duration, errorType, java.util.List.of());
    }

    public enum Kind { TEST, STEP, ACTION, WAIT, ASSERT, API, DB, LOCATOR }
    public enum Status { START, PASS, TIMEOUT, FAIL, SKIP }
}
