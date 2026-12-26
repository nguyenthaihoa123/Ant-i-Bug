package ant.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

public final class AntDataExtension implements BeforeEachCallback, AfterEachCallback {
    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(AntDataExtension.class);
    private static final String DATA_SCOPE = "data-scope";

    @Override
    public void beforeEach(ExtensionContext context) {
        var store = context.getStore(NAMESPACE);
        Row row = store.get(Row.class, Row.class);
        if (row == null) {
            var options = options(context);
            var selected = load(context.getRequiredTestClass(), options, true);
            row = selected.getFirst().resolved(options.seed(), "");
        }
        store.put(DATA_SCOPE, AntMapData.activate(row.resource(), row.data()));
    }

    public record Row(String resource, int index, JsonNode data) {
        public Row resolved() { return resolved(Long.MIN_VALUE, ""); }

        public Row resolved(long seed, String browser) {
            try {
                return new Row(resource, index, AntDynamicData.expand(data, seed, resource, index, browser));
            } catch (IllegalArgumentException invalid) {
                throw new ExtensionConfigurationException("Invalid dynamic data at row " + index);
            }
        }

        public String name() { return data.path("caseName").asText("Row " + index); }
        public void prepare(ExtensionContext context) {
            context.getStore(NAMESPACE).put(Row.class, this);
        }
    }

    public static List<Row> rows(ExtensionContext context) {
        return load(context.getRequiredTestClass(), options(context), false);
    }

    private static AntData options(ExtensionContext context) {
        var annotation = context.getRequiredTestMethod().getAnnotation(AntData.class);
        if (annotation == null || annotation.value().isBlank()) {
            throw new ExtensionConfigurationException("Test requires @AntData with a resource path");
        }
        return annotation;
    }

    static List<Row> load(Class<?> anchor, AntData options, boolean single) {
        String path = options.value().strip();
        if (!path.startsWith("/")) path = "/" + path;
        JsonNode root;
        try (InputStream input = anchor.getResourceAsStream(path)) {
            if (input == null) throw new ExtensionConfigurationException("Missing test data resource: " + path);
            root = AntDataSource.read(path, input);
        } catch (IOException invalid) {
            throw new ExtensionConfigurationException("Cannot read test data resource");
        }
        if (root == null || !(root.isObject() || (root.isArray() && !root.isEmpty()))) {
            throw new ExtensionConfigurationException("Expected an object or nonempty array");
        }
        if (single && root.isArray() && options.cases().length == 0
                && path.toLowerCase(Locale.ROOT).endsWith(".json")) {
            throw new ExtensionConfigurationException("JSON test data must be an object for @Test or specify cases");
        }
        var mapping = mapping(options.mapping());
        var requested = new HashSet<String>();
        for (String name : options.cases()) {
            if (name.isBlank() || !requested.add(name)) throw new ExtensionConfigurationException("Invalid case selection");
        }
        var selected = new HashSet<String>();
        var rows = new ArrayList<Row>();
        int size = root.isObject() ? 1 : root.size();
        for (int i = 0; i < size; i++) {
            JsonNode item = root.isObject() ? root : root.get(i);
            if (!(item instanceof ObjectNode object)) {
                throw new ExtensionConfigurationException("Invalid data row " + (i + 1));
            }
            var data = remap(object, mapping, i + 1);
            if (!requested.isEmpty()) {
                String name = data.path("caseName").textValue();
                if (!requested.contains(name)) continue;
                if (!selected.add(name)) throw new ExtensionConfigurationException("Ambiguous case at row " + (i + 1));
            }
            rows.add(new Row(path, i + 1, data));
        }
        if (selected.size() != requested.size()) throw new ExtensionConfigurationException("Requested case not found");
        if (single && rows.size() != 1) throw new ExtensionConfigurationException("@Test requires exactly one case");
        return List.copyOf(rows);
    }

    private static Map<String, String> mapping(String[] entries) {
        var mapping = new HashMap<String, String>();
        for (String entry : entries) {
            String[] pair = entry.split("=", -1);
            if (pair.length != 2 || pair[0].isBlank() || pair[1].isBlank()
                    || mapping.putIfAbsent(pair[0].strip(), pair[1].strip()) != null) {
                throw new ExtensionConfigurationException("Invalid or duplicate column mapping");
            }
        }
        return mapping;
    }

    private static ObjectNode remap(ObjectNode row, Map<String, String> mapping, int index) {
        if (mapping.isEmpty()) return row;
        if (!mapping.keySet().stream().allMatch(row::has)) {
            throw new ExtensionConfigurationException("Missing mapped field at row " + index);
        }
        var result = row.objectNode();
        row.properties().forEach(field -> {
            String key = mapping.getOrDefault(field.getKey(), field.getKey());
            if (result.has(key)) throw new ExtensionConfigurationException("Duplicate mapped field at row " + index);
            result.set(key, field.getValue());
        });
        return result;
    }

    @Override
    public void afterEach(ExtensionContext context) {
        AntMapData.Scope scope = context.getStore(NAMESPACE).remove(DATA_SCOPE, AntMapData.Scope.class);
        if (scope != null) {
            scope.close();
        }
    }
}
