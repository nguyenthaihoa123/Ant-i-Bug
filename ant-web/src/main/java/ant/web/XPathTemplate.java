package ant.web;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Render XPath string values once, without interpreting any part of a supplied value as XPath. */
final class XPathTemplate {
    private static final Pattern TOKEN = Pattern.compile("'[^']*'|\"[^\"]*\"|\\{\\{PARAM[^}]*}}|//");
    private static final Pattern PARAM = Pattern.compile("\\{\\{PARAM([1-9][0-9]*)}}");

    private XPathTemplate() {}

    static String render(String xpath, boolean scoped, Object[] values, Set<Integer> used) {
        var result = new StringBuilder();
        Matcher tokens = TOKEN.matcher(xpath);
        int end = 0;
        while (tokens.find()) {
            result.append(xpath, end, tokens.start());
            String token = tokens.group();
            if (token.equals("//")) {
                // Playwright scopes only the first //, so also scope subsequent union paths.
                int i = tokens.start() - 1;
                while (i >= 0 && Character.isWhitespace(xpath.charAt(i))) i--;
                if (scoped && (i < 0 || xpath.charAt(i) == '|' || xpath.charAt(i) == '(')) result.append('.');
                result.append(token);
            } else if (token.contains("{{PARAM")) {
                boolean quoted = token.charAt(0) != '{';
                String pattern = quoted ? token.substring(1, token.length() - 1) : token;
                Matcher params = PARAM.matcher(pattern);
                StringBuilder value = new StringBuilder();
                int offset = 0;
                while (params.find()) {
                    String prefix = pattern.substring(offset, params.start());
                    if (prefix.contains("{{PARAM")) throw malformed();
                    int index = Integer.parseInt(params.group(1));
                    if (index > values.length) throw new IllegalArgumentException("Missing {{PARAM" + index + "}}");
                    if (values[index - 1] == null) throw new IllegalArgumentException("Null {{PARAM" + index + "}}");
                    used.add(index);
                    value.append(prefix).append(values[index - 1]);
                    offset = params.end();
                }
                String suffix = pattern.substring(offset);
                if (offset == 0 || suffix.contains("{{PARAM")) throw malformed();
                result.append(literal(value.append(suffix).toString()));
            } else {
                result.append(token);
            }
            end = tokens.end();
        }
        String tail = xpath.substring(end);
        if (tail.contains("{{PARAM")) throw malformed();
        return result.append(tail).toString();
    }

    private static IllegalArgumentException malformed() {
        return new IllegalArgumentException("XPath parameters start at {{PARAM1}}");
    }

    private static String literal(String value) {
        if (!value.contains("'")) return "'" + value + "'";
        if (!value.contains("\"")) return "\"" + value + "\"";
        return "concat('" + value.replace("'", "', \"'\", '") + "')";
    }
}
