package ant.cli;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

record ReportArchive(Path path, String fingerprint, List<String> entries, String runId, Manifest manifest,
                     int failures, Counts totals, Invocations legacyInvocations) {
    private static final int MAX_JSON = 16 * 1024 * 1024;
    private static final long MAX_CONTENT = 2L * 1024 * 1024 * 1024;
    private static final Pattern ASSET = Pattern.compile("assets/[1-9][0-9]*-[a-zA-Z0-9_-]+\\.[a-zA-Z0-9]+");
    static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    record Counts(long passed, long failed, long skipped, long recovered, long retries, long durationMs) {
        Counts plus(Counts other) {
            return new Counts(passed + other.passed, failed + other.failed, skipped + other.skipped,
                    recovered + other.recovered, retries + other.retries, durationMs + other.durationMs);
        }
    }

    record Invocations(int started, int passed, int failed, int skipped, int aborted) {}

    record CaseKey(String id, String environment, String platform) {}

    record CaseResult(String id, String name, String suite, String environment, String platform, String status,
                      int attempts, boolean recovered, long durationMs, String errorType, String anchor) {
        CaseKey key() { return new CaseKey(id, environment, platform); }
    }

    record Selection(List<String> suites, List<String> excludeSuites, List<String> tags, List<String> excludeTags,
                     boolean rerun) {}

    record Manifest(String project, String branch, String commit, String group, String scope, String environment,
                    List<String> browsers, Instant startedAt, int shard, int expectedShards, Selection selection,
                    List<CaseResult> cases) {}

    static String fingerprint(Path source) throws IOException {
        try (var stream = new DigestInputStream(Files.newInputStream(source), MessageDigest.getInstance("SHA-256"))) {
            stream.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(stream.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static ReportArchive read(Path source, String fingerprint) throws IOException {
        try (var zip = new ZipFile(source.toFile())) {
            List<String> entries = validateEntries(zip);
            JsonNode root;
            try (var input = zip.getInputStream(zip.getEntry("result.json"))) {
                byte[] data = input.readNBytes(MAX_JSON + 1);
                require(data.length <= MAX_JSON, "result.json is too large");
                root = JSON.readTree(data);
            }
            require(root != null && integer(root, "schemaVersion") == 1, "Unsupported report schema");
            JsonNode run = root.path("run");
            require(string(run, "report").equals("index.html"), "Expected a portable Ant report");
            int failures = integer(run, "failures");
            if (!root.has("dashboard")) {
                require(!root.has("manifest"), "Expected dashboard totals with a manifest");
                var invocations = new Invocations(integer(run, "started"), integer(run, "passed"), failures,
                        integer(run, "skipped"), integer(run, "aborted"));
                return new ReportArchive(source, fingerprint, entries, string(run, "runId"), null, failures,
                        null, invocations);
            }
            JsonNode dashboard = root.path("dashboard");
            var counts = new Counts(integer(dashboard, "passed"), integer(dashboard, "failed"),
                    integer(dashboard, "skipped"), integer(dashboard, "recovered"), integer(dashboard, "retries"),
                    nonnegative(dashboard, "durationMs"));
            require(integer(dashboard, "total") == counts.passed + counts.failed + counts.skipped,
                    "Dashboard case counts do not match");
            Manifest manifest = root.has("manifest") ? manifest(root.path("manifest"), counts) : null;
            return new ReportArchive(source, fingerprint, entries, string(run, "runId"),
                    manifest, failures, counts, null);
        } catch (IOException | IllegalArgumentException error) {
            // A JSON parser error can include source text. Keep archive diagnostics limited to field names.
            String reason = error instanceof IllegalArgumentException ? error.getMessage() : "Unreadable Ant report";
            throw new IOException(source.getFileName() + ": " + reason);
        }
    }

    private static List<String> validateEntries(ZipFile zip) {
        var names = new HashSet<String>();
        var files = new ArrayList<String>();
        long total = 0;
        for (var entry : Collections.list(zip.entries())) {
            String name = entry.getName();
            require(names.add(name.toLowerCase(Locale.ROOT)), "Duplicate ZIP entry");
            if (name.equals("assets/") && entry.isDirectory()) continue;
            require(name.equals("index.html") || name.equals("result.json") || ASSET.matcher(name).matches(),
                    "Unsupported ZIP entry");
            require(entry.getSize() >= 0 && entry.getSize() <= MAX_CONTENT - total, "ZIP content exceeds 2 GiB");
            total += entry.getSize();
            files.add(name);
        }
        require(files.contains("index.html") && files.contains("result.json"), "Expected index.html and result.json");
        return files.stream().sorted().toList();
    }

    private static Manifest manifest(JsonNode manifest, Counts counts) {
        require(integer(manifest, "schemaVersion") == 1, "Unsupported manifest schema");
        int shard = integer(manifest, "shard");
        int expected = integer(manifest, "expectedShards");
        require(shard > 0 && shard <= expected && expected <= 999999, "Invalid shard numbers");
        var filter = manifest.path("selection");
        var selection = new Selection(filterList(filter, "suites"), filterList(filter, "excludeSuites"),
                filterList(filter, "tags"), filterList(filter, "excludeTags"), flag(filter, "rerun"));
        List<CaseResult> cases = cases(manifest.path("cases"));
        var actual = new Counts(0, 0, 0, 0, 0, 0);
        for (var entry : cases) {
            actual = actual.plus(new Counts(entry.status.equals("PASS") ? 1 : 0,
                    entry.status.equals("FAIL") ? 1 : 0, entry.status.equals("SKIP") ? 1 : 0,
                    entry.recovered ? 1 : 0, entry.attempts - 1, entry.durationMs));
        }
        require(counts.equals(actual), "Manifest cases do not match dashboard totals");
        Instant time;
        try {
            time = Instant.parse(string(manifest, "startedAt"));
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("Invalid startedAt");
        }
        String group = string(manifest, "group");
        String project = string(manifest, "project");
        require(!group.isBlank() && !project.isBlank(), "Expected a project and run group");
        return new Manifest(project, string(manifest, "branch"), string(manifest, "commit"), group,
                string(manifest, "scope"), string(manifest, "environment"), filterList(manifest, "browsers"),
                time, shard, expected, selection, cases);
    }

    private static List<CaseResult> cases(JsonNode list) {
        require(list.isArray(), "Expected manifest cases");
        var keys = new HashSet<CaseKey>();
        var anchors = new HashSet<String>();
        var results = new ArrayList<CaseResult>();
        for (var node : list) {
            var item = new CaseResult(string(node, "id"), string(node, "name"), string(node, "suite"),
                    string(node, "environment"), string(node, "platform"), string(node, "status"),
                    integer(node, "attempts"), flag(node, "recovered"), nonnegative(node, "durationMs"),
                    string(node, "errorType"), string(node, "anchor"));
            require(Set.of("PASS", "FAIL", "SKIP").contains(item.status) && item.attempts > 0
                            && (!item.recovered || item.status.equals("PASS") && item.attempts > 1),
                    "Invalid case status or attempts");
            require(!item.id.isBlank() && item.anchor.matches("case-[1-9][0-9]*")
                            && anchors.add(item.anchor) && keys.add(item.key()),
                    "Invalid or duplicate case identity");
            results.add(item);
        }
        return List.copyOf(results);
    }

    private static List<String> filterList(JsonNode node, String field) {
        var array = node.path(field);
        require(array.isArray(), "Expected string list " + field);
        var values = new ArrayList<String>();
        for (var item : array) {
            require(item.isTextual(), "Expected string list " + field);
            values.add(item.textValue());
        }
        return values.stream().distinct().sorted().toList();
    }

    private static String string(JsonNode node, String field) {
        var value = node.path(field);
        require(value.isTextual(), "Expected text field " + field);
        return value.textValue();
    }

    private static int integer(JsonNode node, String field) {
        long value = nonnegative(node, field);
        require(value <= Integer.MAX_VALUE, "Integer out of range " + field);
        return (int) value;
    }

    private static long nonnegative(JsonNode node, String field) {
        var value = node.path(field);
        require(value.isIntegralNumber() && value.canConvertToLong() && value.longValue() >= 0,
                "Expected nonnegative integer " + field);
        return value.longValue();
    }

    private static boolean flag(JsonNode node, String field) {
        var value = node.path(field);
        require(value.isBoolean(), "Expected boolean field " + field);
        return value.booleanValue();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    void copyTo(ZipOutputStream output, String prefix) throws IOException {
        if (!fingerprint.equals(fingerprint(path))) throw new IOException("Report changed during merge");
        try (var zip = new ZipFile(path.toFile())) {
            for (String name : entries) {
                var source = zip.getEntry(name);
                output.putNextEntry(new ZipEntry(prefix + name));
                try (var input = zip.getInputStream(source)) {
                    byte[] buffer = new byte[8192];
                    long left = source.getSize();
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        left -= count;
                        if (left < 0) throw new IOException("Invalid ZIP entry size");
                        output.write(buffer, 0, count);
                    }
                    if (left != 0) throw new IOException("Truncated ZIP entry");
                }
                output.closeEntry();
            }
        }
    }
}
