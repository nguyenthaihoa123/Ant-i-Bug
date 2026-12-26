package ant.data;

import com.fasterxml.jackson.databind.JsonNode;

public final class AntMapData {
    private static final ThreadLocal<TestData> CURRENT_DATA = new ThreadLocal<>();

    private AntMapData() {
    }

    public static String mapData(String reference) {
        JsonNode value = node(reference);
        if (value.isTextual() || value.isNumber() || value.isBoolean()) return value.asText();
        throw new IllegalArgumentException(
                "Data field " + reference + " in " + CURRENT_DATA.get().resource() + " must be a string, number, or boolean.");
    }

    public static JsonNode node(String reference) {
        if (reference == null || !reference.startsWith("#") || reference.substring(1).isBlank()) {
            throw new IllegalArgumentException("Expected a data reference such as #email.");
        }

        TestData data = CURRENT_DATA.get();
        if (data == null) {
            throw new IllegalStateException("mapData() requires an active test with @AntData.");
        }

        JsonNode value = data.fields().get(reference.substring(1));
        if (value == null && reference.contains(".")) {
            value = data.fields();
            for (String key : reference.substring(1).split("\\.", -1)) {
                value = value.get(key);
                if (value == null) break;
            }
        }
        if (value == null) {
            throw new IllegalArgumentException("Data field " + reference + " was not found in " + data.resource() + ".");
        }
        return value.deepCopy();
    }

    static Scope activate(String resource, JsonNode fields) {
        TestData previous = CURRENT_DATA.get();
        CURRENT_DATA.set(new TestData(resource, fields));
        return new Scope(previous);
    }

    private record TestData(String resource, JsonNode fields) {
    }

    static final class Scope {
        private final TestData previous;

        private Scope(TestData previous) {
            this.previous = previous;
        }

        void close() {
            if (previous == null) {
                CURRENT_DATA.remove();
            } else {
                CURRENT_DATA.set(previous);
            }
        }
    }
}
