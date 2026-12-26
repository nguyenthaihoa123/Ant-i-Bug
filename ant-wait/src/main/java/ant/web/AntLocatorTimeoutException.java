package ant.web;

import com.microsoft.playwright.TimeoutError;

public final class AntLocatorTimeoutException extends TimeoutError {
    public AntLocatorTimeoutException(String operation, String target, double millis, String diagnostics) {
        super(operation + " timed out for " + target + " after " + (long) millis + " ms. " + diagnostics);
    }
}
