package ant.event;

import java.util.regex.Pattern;

/** Redact the remainder of a sensitive field, including quoted values and cookie lists. */
public final class AntMask {
    // An underscore is a word character, but also separates keys such as session_token.
    private static final Pattern FIELD = Pattern.compile(
            "(?i)(?:(?:\\b|(?<=_))(?:password|passwd|pwd|(?:access[-_]?|refresh[-_]?|id[-_]?)?token|"
            + "(?:set-)?cookie|authorization|api[-_]?key|secret|input(?:Value)?|sensitive[-_]?input)"
            + "[\"']?\\s*[:=]|\\bbearer\\s+|https?://[^/\\s]*@)");

    private AntMask() {}

    public static String redact(String text) {
        if (text == null) return null;
        var match = FIELD.matcher(text);
        return match.find() ? text.substring(0, match.start()) + "[REDACTED]" : text;
    }
}
