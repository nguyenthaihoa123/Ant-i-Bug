package ant.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static ant.cli.ReportArchive.JSON;
import static org.junit.jupiter.api.Assertions.*;

class ReportMergerTest {
    @TempDir Path temp;

    @Test void detectsDuplicateZipsAndTracksOnlyObservedCases() throws IOException {
        Path input = Files.createDirectory(temp.resolve("inputs"));
        Path first = input.resolve("01.zip");
        write(first, result("run-one", 1, 1, 2, "a", "PASS", "main"), null);
        Files.copy(first, input.resolve("copy.zip"));
        write(input.resolve("02.zip"), result("run-two", 2, 1, 2, "a", "FAIL", "main"), null);
        write(input.resolve("03.zip"), result("run-two", 2, 2, 2, "b", "PASS", "main"), null);
        write(input.resolve("04.zip"), result("run-three", 3, 1, 1, "a", "PASS", "main"), null);
        write(input.resolve("other-branch.zip"), result("other-branch", 2, 1, 1, "a", "FAIL", "feature"), null);
        Path output = temp.resolve("result.zip");

        assertEquals(0, AntCli.run("report", "merge", input.toString(), "--out=" + output));
        try (var zip = new ZipFile(output.toFile())) {
            JsonNode merged = JSON.readTree(zip.getInputStream(zip.getEntry("global-result.json")));
            assertNotNull(zip.getEntry("index.html"));
            assertEquals(6, merged.path("inputArchives").asInt());
            assertEquals(1, merged.path("duplicateArchives").asInt());
            assertEquals("INCOMPLETE", merged.at("/runs/0/status").asText());
            assertEquals(2, merged.at("/runs/0/missingShards/0/first").asInt());
            assertEquals(2, merged.at("/runs/0/missingShards/0/last").asInt());
            assertEquals(2, merged.at("/runs/1/shards").size());
            assertEquals(1, merged.at("/runs/2/totals/failed").asInt());
            assertEquals("NEW", merged.at("/changes/0/status").asText());
            assertEquals("FIRST_OBSERVED", merged.at("/changes/1/status").asText());
            assertEquals("FIXED", merged.at("/changes/2/status").asText());
            assertEquals("run-two", merged.at("/changes/2/previousGroup").asText());
            for (var change : merged.path("changes")) {
                String page = change.at("/test/report").asText().split("#")[0];
                assertNotNull(zip.getEntry(page));
                assertNotNull(zip.getEntry(page.replace("index.html", "assets/1-screenshot.png")));
            }
        }
    }

    @Test void preservesLegacyAndCountsRetryOnce() throws IOException {
        Path input = Files.createDirectory(temp.resolve("inputs"));
        var old = result("legacy", 1, 1, 1, "a", "PASS", "main");
        old.remove("manifest");
        write(input.resolve("legacy.zip"), old, null);
        var earliest = old.deepCopy();
        earliest.remove("dashboard");
        ((ObjectNode) earliest.path("run")).put("started", 2).put("aborted", 1).put("passed", 1).put("skipped", 0);
        write(input.resolve("older.zip"), earliest, null);
        var retry = result("retry", 1, 1, 1, "a", "PASS", "main");
        ((ObjectNode) retry.at("/manifest/cases/0")).put("attempts", 2).put("recovered", true);
        ((ObjectNode) retry.path("dashboard")).put("recovered", 1).put("retries", 1);
        write(input.resolve("retry.zip"), retry, null);
        Path output = temp.resolve("result.zip");

        ReportMerger.merge(input, output);
        try (var zip = new ZipFile(output.toFile())) {
            JsonNode merged = JSON.readTree(zip.getInputStream(zip.getEntry("global-result.json")));
            assertEquals(1, merged.at("/runs/0/cases").size());
            assertEquals(1, merged.at("/runs/0/totals/recovered").asInt());
            assertEquals(1, merged.at("/runs/0/totals/retries").asInt());
            assertEquals("LEGACY", merged.at("/runs/1/status").asText());
            assertTrue(merged.at("/runs/1/cases").isEmpty());
            assertTrue(merged.at("/runs/2/totals").isNull());
            assertEquals(1, merged.at("/runs/2/legacyInvocations/aborted").asInt());
        }
    }

    @Test void refusesShardConflictsAndUnsafeArchivePathsWithoutWritingOutput() throws IOException {
        Path input = Files.createDirectory(temp.resolve("inputs"));
        Path output = temp.resolve("result.zip");
        write(input.resolve("a.zip"), result("run", 1, 1, 2, "a", "PASS", "main"), null);
        write(input.resolve("b.zip"), result("run", 1, 1, 2, "a", "FAIL", "main"), null);
        IOException conflict = assertThrows(IOException.class, () -> ReportMerger.merge(input, output));
        assertTrue(conflict.getMessage().contains("conflicting archives for shard 1"));
        assertFalse(Files.exists(output));
        Files.delete(input.resolve("b.zip"));
        write(input.resolve("unsafe.zip"), result("run", 1, 2, 2, "b", "PASS", "main"), "assets/../unsafe.txt");
        assertThrows(IOException.class, () -> ReportMerger.merge(input, output));
        assertFalse(Files.exists(output));
    }

    @Test void keepsExpiredEvidenceWithinThirtyDaysAndComparesMatchingWorkflows() throws IOException {
        Path input = Files.createDirectory(temp.resolve("history-input"));
        Path context = temp.resolve("collection.json");
        write(input.resolve("old.zip"), result("101.1", 1, 1, 1, "a", "PASS", "main"), null);
        write(input.resolve("failure.zip"), result("102.1", 3, 1, 2, "a", "FAIL", "main"), null);
        Files.copy(input.resolve("failure.zip"), input.resolve("duplicate.zip"));
        var older = source("Ant verification", 101, 1, 1, "old.zip");
        var failure = source("Ant verification", 102, 3, 2, "failure.zip");
        JSON.writeValue(context.toFile(), new CiReportHistory.Context(1, "orders", "main",
                "2026-12-04T00:00:00Z", List.of(older, failure), null));
        Path first = temp.resolve("first.zip");
        ReportMerger.merge(input, first, context);
        CiReportHistory.Snapshot previous;
        try (var archive = new ZipFile(first.toFile())) {
            previous = JSON.readValue(archive.getInputStream(archive.getEntry("history.json")),
                    CiReportHistory.Snapshot.class);
            var result = JSON.readTree(archive.getInputStream(archive.getEntry("global-result.json")));
            assertEquals(1, result.path("duplicateArchives").asInt());
            assertEquals("NEW", result.at("/history/runs/1/cases/0/change").asText());
        }

        Path current = Files.createDirectory(temp.resolve("history-current"));
        write(current.resolve("fix.zip"), result("103.1", 4, 1, 1, "a", "PASS", "main"), null);
        write(current.resolve("quickstart.zip"), result("104.1", 5, 1, 1, "a", "FAIL", "main"), null);
        var fix = source("Ant verification", 103, 4, 1, "fix.zip");
        var other = source("Ant Quickstart", 104, 5, 1, "quickstart.zip");
        var unavailable = source("Ant Quickstart", 105, 6, 1, null);
        JSON.writeValue(context.toFile(), new CiReportHistory.Context(1, "orders", "main",
                "2027-01-02T00:00:00Z", List.of(fix, other, unavailable, fix), previous));
        assertThrows(IOException.class, () -> ReportMerger.merge(current, temp.resolve("repeat.zip"), context));
        JSON.writeValue(context.toFile(), new CiReportHistory.Context(1, "orders", "main",
                "2027-01-02T00:00:00Z", List.of(fix, other, unavailable), previous));
        Path second = temp.resolve("second.zip");
        ReportMerger.merge(current, second, context);
        try (var archive = new ZipFile(second.toFile())) {
            var rows = JSON.readTree(archive.getInputStream(archive.getEntry("global-result.json"))).at("/history/runs");
            assertEquals(4, rows.size());
            assertEquals("INCOMPLETE", rows.at("/0/status").asText());
            assertEquals(2, rows.at("/0/missingShards/0").asInt());
            assertTrue(rows.at("/0/shards/0/report").isNull());
            assertEquals(1, rows.at("/0/totals/failed").asInt());
            assertEquals("FIXED", rows.at("/1/cases/0/change").asText());
            assertEquals("FIRST_OBSERVED", rows.at("/2/cases/0/change").asText());
            assertEquals("UNAVAILABLE", rows.at("/3/status").asText());
        }
    }

    @Test void tracksRuntimeScopesAcrossAttemptsAndExpiresThemAtThirtyDays() throws IOException {
        Path input = Files.createDirectory(temp.resolve("mixed-input"));
        Path empty = Files.createDirectory(temp.resolve("mixed-empty"));
        Path context = temp.resolve("mixed.json");
        var sources = new java.util.ArrayList<CiReportHistory.Input>();
        for (String scope : List.of("java-linux", "python-linux", "python-windows")) {
            var payload = result("201.1", 1, 1, 1, "same-case", scope.equals("python-linux") ? "FAIL" : "PASS", "main");
            ((ObjectNode) payload.path("manifest")).put("scope", scope);
            String file = scope + ".zip";
            write(input.resolve(file), payload, null);
            sources.add(runtimeSource(1, scope, file));
        }
        var fix = result("201.2", 2, 1, 1, "same-case", "PASS", "main");
        ((ObjectNode) fix.path("manifest")).put("scope", "python-linux");
        write(input.resolve("fixed.zip"), fix, null);
        sources.add(runtimeSource(2, "python-linux", "fixed.zip"));
        sources.add(runtimeSource(2, "python-windows", null));
        sources.add(runtimeSource(2, "java-linux", null));
        Path first = temp.resolve("mixed.zip");
        JSON.writeValue(context.toFile(), new CiReportHistory.Context(1, "orders", "main",
                "2026-12-02T00:00:00Z", sources, null));
        ReportMerger.merge(input, first, context);
        CiReportHistory.Snapshot previous;
        try (var archive = new ZipFile(first.toFile())) {
            previous = JSON.readValue(archive.getInputStream(archive.getEntry("history.json")),
                    CiReportHistory.Snapshot.class);
            var rows = JSON.readTree(archive.getInputStream(archive.getEntry("global-result.json"))).at("/history/runs");
            assertEquals(6, rows.size());
            assertEquals("UNAVAILABLE", rows.at("/3/status").asText());
            assertEquals("FIXED", rows.at("/4/cases/0/change").asText());
            assertEquals("UNAVAILABLE", rows.at("/5/status").asText());
        }
        JSON.writeValue(context.toFile(), new CiReportHistory.Context(1, "orders", "main",
                "2026-12-02T00:00:00Z", sources, previous));
        Path repeat = temp.resolve("mixed-repeat.zip");
        ReportMerger.merge(input, repeat, context);
        try (var archive = new ZipFile(repeat.toFile())) {
            var snapshot = JSON.readValue(archive.getInputStream(archive.getEntry("history.json")),
                    CiReportHistory.Snapshot.class);
            assertEquals(previous, snapshot);
        }
        Path retained = temp.resolve("mixed-retained.zip");
        JSON.writeValue(context.toFile(), new CiReportHistory.Context(1, "orders", "main",
                "2026-12-31T00:00:00Z", List.of(), previous));
        ReportMerger.merge(empty, retained, context);
        try (var archive = new ZipFile(retained.toFile())) {
            var rows = JSON.readTree(archive.getInputStream(archive.getEntry("global-result.json"))).at("/history/runs");
            assertEquals(6, rows.size());
            assertTrue(rows.at("/1/cases/0/report").isNull());
            assertEquals("FAIL", rows.at("/1/status").asText());
        }
        Path evicted = temp.resolve("mixed-evicted.zip");
        JSON.writeValue(context.toFile(), new CiReportHistory.Context(1, "orders", "main",
                "2027-01-01T00:00:00Z", List.of(), previous));
        ReportMerger.merge(empty, evicted, context);
        try (var archive = new ZipFile(evicted.toFile())) {
            var rows = JSON.readTree(archive.getInputStream(archive.getEntry("global-result.json"))).at("/history/runs");
            assertEquals(3, rows.size());
            assertEquals(2, rows.at("/0/source/key/attempt").asInt());
        }
    }

    private static CiReportHistory.Input runtimeSource(int attempt, String scope, String file) {
        var key = new CiReportHistory.RunKey("Ant Python verification", 201, attempt, scope);
        var source = new CiReportHistory.Source(key, "main", "commit-" + attempt,
                "2026-12-0" + attempt + "T00:00:00Z", "success", 1);
        return new CiReportHistory.Input(source, file == null ? Map.of() : Map.of(1, file));
    }

    private static CiReportHistory.Input source(String workflow, long id, int day, int expected, String file) {
        var source = new CiReportHistory.Source(new CiReportHistory.RunKey(workflow, id, 1), "main", "commit-" + day,
                "2026-12-0" + day + "T00:00:00Z", "success", expected);
        return new CiReportHistory.Input(source, file == null ? Map.of() : Map.of(1, file));
    }

    private static ObjectNode result(String group, int day, int shard, int expected, String id, String status,
                                     String branch) {
        var root = JSON.createObjectNode().put("schemaVersion", 1);
        int failed = "FAIL".equals(status) ? 1 : 0;
        root.putObject("run").put("runId", group).put("report", "index.html").put("failures", failed);
        root.putObject("dashboard").put("total", 1).put("passed", 1 - failed).put("failed", failed).put("skipped", 0)
                .put("recovered", 0).put("retries", 0).put("durationMs", 12);
        var manifest = root.putObject("manifest").put("schemaVersion", 1).put("project", "orders")
                .put("branch", branch).put("commit", "commit-" + day).put("group", group).put("scope", "smoke")
                .put("environment", "Local")
                .put("startedAt", "2026-12-0" + day + "T00:00:00Z").put("shard", shard).put("expectedShards", expected);
        manifest.putArray("browsers").add("CHROMIUM");
        var selection = manifest.putObject("selection").put("rerun", false);
        for (String field : new String[]{"suites", "excludeSuites", "tags", "excludeTags"}) selection.putArray(field);
        manifest.putArray("cases").addObject().put("id", id).put("name", "Check " + id).put("suite", "OrdersTest")
                .put("environment", "Local").put("platform", "chromium").put("status", status).put("attempts", 1)
                .put("recovered", false).put("durationMs", 12).put("errorType", "").put("anchor", "case-1");
        return root;
    }

    private static void write(Path target, ObjectNode result, String unsafe) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(target))) {
            add(zip, "result.json", JSON.writeValueAsBytes(result));
            add(zip, "index.html", "<details id='case-1'></details>".getBytes(StandardCharsets.UTF_8));
            add(zip, "assets/1-screenshot.png", new byte[]{1});
            if (unsafe != null) add(zip, unsafe, new byte[]{1});
        }
    }

    private static void add(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }
}
