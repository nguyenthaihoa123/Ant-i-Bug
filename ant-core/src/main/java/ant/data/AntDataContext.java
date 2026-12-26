package ant.data;

import ant.core.AntCore;
import java.util.NoSuchElementException;
import java.util.Objects;

/** Values shared by steps of the current attempt only. Never persisted in a report. */
public final class AntDataContext {
    private AntDataContext() {}

    public static void put(String key, Object value) {
        if (key == null || key.isBlank()) throw new IllegalArgumentException("Blank context key");
        AntCore.data().put(key, Objects.requireNonNull(value, "value"));
    }

    public static <T> T get(String key, Class<T> type) {
        Object value = AntCore.data().get(key);
        if (value == null) throw new NoSuchElementException("No AntDataContext entry for " + key);
        return type.cast(value);
    }

    public static String get(String key) { return get(key, String.class); }
    public static boolean contains(String key) { return AntCore.data().containsKey(key); }
    public static void remove(String key) { AntCore.data().remove(key); }
    public static void clear() { AntCore.data().clear(); }
}
