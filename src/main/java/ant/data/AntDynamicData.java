package ant.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolve once per logical row. A retry receives the same resolved tree. */
public final class AntDynamicData {
    private static final Pattern TOKEN = Pattern.compile("\\$\\{([^{}]+)}");
    private final RandomGenerator generator;

    private AntDynamicData(RandomGenerator generator) {
        this.generator = generator;
    }

    public static String resolve(String text) {
        return new AntDynamicData(ThreadLocalRandom.current()).substitute(text);
    }

    private String substitute(String text) {
        return TOKEN.matcher(text).replaceAll(match -> Matcher.quoteReplacement(generate(match.group(1))));
    }

    static JsonNode expand(JsonNode value, long seed, String resource, int index, String browser) {
        if (seed == Long.MIN_VALUE) return new AntDynamicData(ThreadLocalRandom.current()).expand(value);
        String key = seed + ":" + resource + ":" + index + ":" + browser;
        long derived = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        return new AntDynamicData(new SplittableRandom(derived)).expand(value);
    }

    private JsonNode expand(JsonNode value) {
        if (value.isTextual()) return TextNode.valueOf(substitute(value.textValue()));
        if (value instanceof ObjectNode object) {
            var copy = object.objectNode();
            object.properties().forEach(entry -> copy.set(entry.getKey(), expand(entry.getValue())));
            return copy;
        }
        if (value instanceof ArrayNode array) {
            var copy = array.arrayNode();
            array.forEach(item -> copy.add(expand(item)));
            return copy;
        }
        return value;
    }

    private String generate(String token) {
        String[] parts = token.split(":", 2);
        String argument = parts.length == 2 ? parts[1] : "";
        return switch (parts[0]) {
            case "today" -> formatToday(argument);
            case "randomString", "randomDigits" -> {
                int size;
                try {
                    size = argument.isEmpty() ? 10 : Integer.parseInt(argument);
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Invalid dynamic data length");
                }
                if (size < 1 || size > 4096) throw new IllegalArgumentException("Invalid dynamic data length");
                yield random(parts[0].equals("randomDigits") ? "0123456789" : "abcdefghijklmnopqrstuvwxyz0123456789", size);
            }
            default -> switch (token) {
                case "uuid" -> uuid().toString();
                case "randomEmail" -> "ant-" + uuid() + "@example.test";
                case "randomPhone" -> "09" + random("0123456789", 8);
                case "randomName" -> "Ant " + random("abcdefghijklmnopqrstuvwxyz", 8);
                default -> throw new IllegalArgumentException("Unknown AntData placeholder");
            };
        };
    }

    private static String formatToday(String pattern) {
        try {
            return LocalDate.now().format(pattern.isEmpty() ? DateTimeFormatter.ISO_LOCAL_DATE
                    : DateTimeFormatter.ofPattern(pattern));
        } catch (IllegalArgumentException | java.time.DateTimeException invalid) {
            throw new IllegalArgumentException("Invalid AntData date format");
        }
    }

    private UUID uuid() {
        if (generator instanceof ThreadLocalRandom) return UUID.randomUUID();
        return new UUID((generator.nextLong() & 0xffffffffffff0fffL) | 0x4000L,
                (generator.nextLong() & 0x3fffffffffffffffL) | Long.MIN_VALUE);
    }

    private String random(String alphabet, int size) {
        var result = new StringBuilder(size);
        for (int i = 0; i < size; i++) result.append(alphabet.charAt(generator.nextInt(alphabet.length())));
        return result.toString();
    }
}
