package ant.web;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parse annotation entries once. Only XPath entries interpret a top-level | as a separator. */
public final class AntLocator {
    private static final Pattern PARAM = Pattern.compile("\\{\\{PARAM([1-9][0-9]*)}}");

    private AntLocator() {}

    public static AntBy any(String... entries) { return parse(AntType.CSS, entries); }

    static AntBy parse(AntType fallback, String[] entries) {
        if (entries.length == 0) throw new IllegalArgumentException("Empty locator list");
        var choices = Arrays.stream(entries).map(s -> entry(fallback, s)).toList();
        return choices.size() == 1 ? choices.getFirst() : AntBy.ordered(choices);
    }

    private static AntBy entry(AntType fallback, String entry) {
        int split = entry.indexOf('=');
        String prefix = split < 0 ? "" : entry.substring(0, split).strip().toLowerCase(Locale.ROOT);
        AntType explicit = switch (prefix) {
            case "xpath" -> AntType.XPATH;
            case "css" -> AntType.CSS;
            case "testid", "test_id" -> AntType.TEST_ID;
            case "label" -> AntType.LABEL;
            case "text" -> AntType.TEXT;
            default -> null;
        };
        AntType type = explicit == null ? fallback : explicit;
        String value = explicit == null ? entry : entry.substring(split + 1);
        if (type == AntType.XPATH) return AntBy.xpath(value);
        if (value.contains("{{PARAM")) {
            return AntBy.template((params, used) -> fixed(type, interpolate(value, params, used, type)));
        }
        return fixed(type, value);
    }

    private static String interpolate(String template, Object[] params, Set<Integer> used, AntType type) {
        if (PARAM.matcher(template).replaceAll("").contains("{{PARAM"))
            throw new IllegalArgumentException("Expected {{PARAM1}} or higher");
        return PARAM.matcher(template).replaceAll(match -> {
            int index = Integer.parseInt(match.group(1));
            if (index > params.length || params[index-1] == null)
                throw new IllegalArgumentException("Missing locator parameter " + index);
            used.add(index);
            String value = params[index-1].toString();
            if (type == AntType.CSS) {
                // Hex escapes are valid in CSS strings and identifiers, including quotes and pipes.
                StringBuilder escaped = new StringBuilder();
                value.codePoints().forEach(cp -> escaped.append('\\').append(Integer.toHexString(cp)).append(' '));
                value = escaped.toString();
            }
            return Matcher.quoteReplacement(value);
        });
    }

    private static AntBy fixed(AntType type, String value) {
        return switch (type) {
            case CSS -> AntBy.css(value);
            case TEST_ID -> AntBy.testId(value);
            case LABEL -> AntBy.label(value);
            case TEXT -> AntBy.text(value);
            case XPATH -> throw new IllegalStateException("XPath uses XPathTemplate");
        };
    }
}
