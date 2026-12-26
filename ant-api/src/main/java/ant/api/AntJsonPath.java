package ant.api;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.spi.json.JacksonJsonProvider;
import com.jayway.jsonpath.spi.mapper.JacksonMappingProvider;
import java.util.List;

public final class AntJsonPath {
    private static final Configuration CONFIG = Configuration.builder()
            .jsonProvider(new JacksonJsonProvider(AntAPI.JSON))
            .mappingProvider(new JacksonMappingProvider(AntAPI.JSON)).build();
    private final DocumentContext document;

    private AntJsonPath(String json) { document = JsonPath.using(CONFIG).parse(json); }
    public static AntJsonPath parse(String json) { return new AntJsonPath(json); }

    public Object get(String path) { return document.read(path); }
    public <T> T get(String path, Class<T> type) { return document.read(path, type); }
    public String getString(String path) { return get(path, String.class); }
    public int getInt(String path) { return get(path, Integer.class); }
    public boolean getBoolean(String path) { return get(path, Boolean.class); }
    public <T> List<T> getList(String path, Class<T> type) {
        Object result = get(path);
        if (!(result instanceof List<?> items)) throw new IllegalArgumentException("Expected a JSON array at " + path);
        return items.stream().map(item -> AntAPI.JSON.convertValue(item, type)).toList();
    }

    public boolean exists(String path) {
        try {
            Object result = get(path);
            return JsonPath.isPathDefinite(path) || !(result instanceof List<?> list) || !list.isEmpty();
        } catch (PathNotFoundException missing) {
            return false;
        }
    }
}
