package ant.data;

import ant.config.AntEnvironment;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Substitute after parsing JSON. A standalone placeholder preserves the source type. */
public final class AntDataMapping {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Pattern TOKEN = Pattern.compile("\\{\\{(data|context|env):([^{}]+)}}");
    private AntDataMapping() {}

    public static JsonNode resource(String path) {
        String name = path.startsWith("/") ? path.substring(1) : path;
        try (var stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(name)) {
            if (stream == null) throw new IllegalArgumentException("Missing request template " + path);
            return parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public static JsonNode parse(String template) {
        try {
            JsonNode root = JSON.readTree(template);
            if (root == null || root.isMissingNode()) throw new IllegalArgumentException("Empty template");
            return resolve(root);
        } catch (IOException e) { throw new IllegalArgumentException("Invalid JSON template", e); }
    }

    private static JsonNode value(String source, String key) {
        return switch (source) {
            case "data" -> AntMapData.node("#" + key);
            case "context" -> JSON.valueToTree(AntDataContext.get(key, Object.class));
            case "env" -> JSON.valueToTree(AntEnvironment.current().get(key));
            default -> throw new IllegalArgumentException("Unknown source " + source);
        };
    }

    private static JsonNode resolve(JsonNode node) {
        if (node.isObject()) {
            var object = JSON.createObjectNode();
            node.properties().forEach(entry -> object.set(entry.getKey(), resolve(entry.getValue())));
            return object;
        }
        if (node.isArray()) {
            var array = JSON.createArrayNode();
            node.forEach(item -> array.add(resolve(item)));
            return array;
        }
        if (!node.isTextual()) return node;
        Matcher matcher = TOKEN.matcher(node.textValue());
        if (matcher.matches()) return value(matcher.group(1), matcher.group(2));
        return JSON.valueToTree(matcher.replaceAll(match -> {
            JsonNode item = value(match.group(1), match.group(2));
            if (item.isContainerNode()) throw new IllegalArgumentException("Embedded values must be scalars");
            return Matcher.quoteReplacement(item.asText());
        }));
    }
}
