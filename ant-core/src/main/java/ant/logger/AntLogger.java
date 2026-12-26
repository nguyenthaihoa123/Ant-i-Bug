package ant.logger;

import ant.core.AntCore;
import ant.event.AntEvent;
import ant.event.AntMask;
import java.util.Locale;

public final class AntLogger {
    public enum Level { DEBUG, INFO, WARN, ERROR, OFF }

    private final Level threshold;
    private final String test;

    public AntLogger(String test, String level) {
        this.test = AntMask.redact(test);
        try {
            threshold = Level.valueOf(level.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid ant.log.level");
        }
    }

    public void log(AntEvent event) {
        Level level = switch (event.status()) {
            case FAIL -> Level.ERROR;
            case TIMEOUT, SKIP -> Level.WARN;
            default -> Level.INFO;
        };
        int depth = event.steps().size();
        if (event.kind() == AntEvent.Kind.STEP && depth > 0) depth--;
        write(level, "  ".repeat(depth) + event.kind() + " " + event.status() + " " + event.action()
                + (event.target().isBlank() ? "" : " " + event.target())
                + (event.errorType().isEmpty() ? "" : " " + event.errorType())
                + " (" + event.duration().toMillis() + " ms)");
    }

    private void write(Level level, String message) {
        if (level.compareTo(threshold) >= 0) {
            System.out.println("[" + level + "] [" + test + "] " + AntMask.redact(message));
        }
    }

    public static void debug(String message) { AntCore.logger().write(Level.DEBUG, message); }
    public static void info(String message) { AntCore.logger().write(Level.INFO, message); }
    public static void warn(String message) { AntCore.logger().write(Level.WARN, message); }
    public static void error(String message) { AntCore.logger().write(Level.ERROR, message); }
}
