package ant.api;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import org.opentest4j.AssertionFailedError;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** JSON Schema 2020-12. Schemas are local test assets. */
public final class AntSchema {
    private final JsonSchema schema;

    private AntSchema(JsonNode node) {
        if (!node.isObject() && !node.isBoolean()) throw new IllegalArgumentException("Invalid JSON schema");
        requireLocalRefs(node);
        schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(node);
    }

    private static void requireLocalRefs(JsonNode node) {
        for (String name : List.of("$ref", "$dynamicRef", "$recursiveRef")) {
            if (node.has(name) && !node.get(name).asText().startsWith("#")) {
                throw new IllegalArgumentException("Only references inside this schema are supported");
            }
        }
        node.forEach(AntSchema::requireLocalRefs);
    }

    public static AntSchema parse(String json) { return new AntSchema(tree(json)); }

    public static AntSchema resource(String path) {
        String name = path.startsWith("/") ? path.substring(1) : path;
        try (var stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(name)) {
            if (stream == null) throw new IllegalArgumentException("Missing schema " + path);
            return parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static JsonNode tree(String json) {
        try {
            var tree = AntAPI.JSON.readTree(json);
            if (tree == null || tree.isMissingNode()) throw new IllegalArgumentException("Empty JSON document");
            return tree;
        } catch (IOException e) { throw new IllegalArgumentException("Malformed JSON document", e); }
    }

    public List<String> violations(String json) {
        return schema.validate(tree(json)).stream()
                .map(error -> error.getInstanceLocation() + " " + error.getType()).sorted().toList();
    }

    public void verify(String json) {
        AntCore.run(Kind.ASSERT, "verifySchema", "JSON", () -> {
            var errors = violations(json);
            if (!errors.isEmpty()) throw new AssertionFailedError("JSON schema violations: " + String.join(", ", errors));
        });
    }
}
