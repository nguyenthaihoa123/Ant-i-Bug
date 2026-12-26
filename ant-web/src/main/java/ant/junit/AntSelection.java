package ant.junit;

import java.util.*;
import java.util.regex.Pattern;

record AntSelection(Set<String> suites, Set<String> excluded, Set<String> tags, Set<String> excludedTags,
                    int shard, int total, boolean rerun, boolean allowEmpty) {
    private static final Pattern SUITE = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)*");
    private static final Pattern TAG = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9_.-]*");

    static AntSelection parse(Properties properties) {
        String value = properties.getProperty("ant.shard", "1/1");
        if (!value.matches("[1-9][0-9]{0,5}/[1-9][0-9]{0,5}")) {
            throw new IllegalArgumentException("Expected ant.shard=i/n, starting at 1");
        }
        var parts = value.split("/");
        int shard = Integer.parseInt(parts[0]), total = Integer.parseInt(parts[1]);
        if (shard > total) throw new IllegalArgumentException("ant.shard exceeds shard count");
        return new AntSelection(list(properties, "ant.suite", SUITE), list(properties, "ant.excludeSuite", SUITE),
                list(properties, "ant.tags", TAG), list(properties, "ant.excludeTags", TAG),
                shard, total, flag(properties, "ant.rerun"), flag(properties, "ant.allowEmpty"));
    }

    String folder() { return "shard-" + shard + "-of-" + total; }

    List<String> select(List<String> discovered) {
        var missing = new LinkedHashSet<>(suites);
        for (String name : discovered) {
            missing.remove(name);
            missing.remove(simpleName(name));
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Unknown ant.suite: " + String.join(", ", missing));
        }
        return discovered.stream().filter(this::includes).sorted().toList();
    }

    private static String simpleName(String name) {
        return name.substring(name.lastIndexOf('.') + 1);
    }

    boolean includes(String name) {
        String simple = simpleName(name);
        return (suites.isEmpty() || suites.contains(name) || suites.contains(simple))
                && !excluded.contains(name) && !excluded.contains(simple)
                && Math.floorMod(name.hashCode(), total) == shard - 1;
    }

    private static Set<String> list(Properties properties, String key, Pattern syntax) {
        String raw = properties.getProperty(key);
        if (raw == null) return Set.of();
        var names = new LinkedHashSet<String>();
        for (String part : raw.split(",", -1)) {
            String name = part.strip();
            if (!syntax.matcher(name).matches()) throw new IllegalArgumentException("Invalid list for " + key);
            names.add(name);
        }
        return names;
    }

    private static boolean flag(Properties properties, String key) {
        return switch (properties.getProperty(key, "false")) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Expected true or false for " + key);
        };
    }
}
