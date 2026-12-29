package ant.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static ant.cli.ReportArchive.JSON;

final class ReportMerger {
    private ReportMerger() {}

    record Cohort(String project, String branch, String scope, String environment, List<String> browsers,
                  ReportArchive.Selection selection) {}
    private record Group(Cohort cohort, String label) {}
    record Shard(int number, String report) {}
    record MissingShards(int first, int last) {}
    record LinkedCase(ReportArchive.CaseResult result, String report) {}
    record Run(Cohort cohort, String group, String commit, String startedAt, int expectedShards, String status,
               int runFailures, ReportArchive.Counts totals, List<Shard> shards, List<MissingShards> missingShards,
               List<LinkedCase> cases, ReportArchive.Invocations legacyInvocations) {}
    record Change(String status, Cohort cohort, String group, String previousGroup, LinkedCase test,
                  String previousReport) {}
    record Evidence(ReportArchive archive, String prefix) {}

    static void merge(Path folder, Path output) throws IOException {
        merge(folder, output, null);
    }

    static void merge(Path folder, Path output, Path historyPath) throws IOException {
        merge(folder, output, historyPath, Set.of());
    }

    static void merge(Path folder, Path output, Path historyPath, Set<String> expectedScopes) throws IOException {
        output = output.toAbsolutePath().normalize();
        if (!zipName(output) || Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Choose a new .zip output file");
        }
        List<Path> inputs;
        try (var files = Files.list(folder)) {
            inputs = files.filter(ReportMerger::zipName)
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).sorted().toList();
        }
        if (inputs.isEmpty() && historyPath == null && expectedScopes.isEmpty()) {
            throw new IOException("No portable Ant report ZIPs found in " + folder);
        }

        var reports = new LinkedHashMap<String, Evidence>();
        var groups = new LinkedHashMap<Group, RunBuilder>();
        var legacy = new ArrayList<Run>();
        var destinations = new LinkedHashMap<ReportArchive, String>();
        var evidence = new LinkedHashMap<String, Evidence>();
        for (var path : inputs) {
            String hash = ReportArchive.fingerprint(path);
            String name = path.getFileName().toString();
            if (reports.containsKey(hash)) {
                evidence.put(name, reports.get(hash));
                continue;
            }
            var archive = ReportArchive.read(path, hash);
            String prefix = "runs/" + (reports.size() + 1) + "/";
            var item = new Evidence(archive, prefix);
            reports.put(hash, item);
            evidence.put(name, item);
            destinations.put(archive, prefix);
            var manifest = archive.manifest();
            if (manifest == null) {
                legacy.add(legacy(archive, prefix));
                continue;
            }
            var cohort = new Cohort(manifest.project(), manifest.branch(), manifest.scope(), manifest.environment(),
                    manifest.browsers(), manifest.selection());
            var group = new Group(cohort, manifest.group());
            groups.computeIfAbsent(group, key -> new RunBuilder(key, manifest)).add(archive, prefix);
        }

        var runs = new ArrayList<>(groups.values().stream().map(RunBuilder::build)
                .sorted(Comparator.comparing(run -> Instant.parse(run.startedAt))).toList());
        var changes = compare(runs);
        runs.addAll(legacy);
        var result = JSON.createObjectNode().put("schemaVersion", 1).put("inputArchives", inputs.size())
                .put("uniqueArchives", reports.size()).put("duplicateArchives", inputs.size() - reports.size());
        result.set("runs", JSON.valueToTree(runs));
        result.set("changes", JSON.valueToTree(changes));
        if (!expectedScopes.isEmpty()) {
            var received = new TreeSet<String>();
            for (var run : runs) {
                if (run.cohort != null && expectedScopes.contains(run.cohort.scope)) received.add(run.cohort.scope);
            }
            var missing = new TreeSet<>(expectedScopes);
            missing.removeAll(received);
            var coverage = result.putObject("scopeCoverage").put("status", missing.isEmpty() ? "COMPLETE" : "INCOMPLETE");
            coverage.set("expected", JSON.valueToTree(new TreeSet<>(expectedScopes)));
            coverage.set("received", JSON.valueToTree(received));
            coverage.set("missing", JSON.valueToTree(missing));
        }
        var history = historyPath == null ? null : CiReportHistory.collect(historyPath, evidence);
        if (history != null) result.set("history", JSON.valueToTree(history.dashboard()));
        var writer = JSON.writerWithDefaultPrettyPrinter();
        write(output, writer.writeValueAsBytes(result), destinations,
                history == null ? null : writer.writeValueAsBytes(history.snapshot()));
    }

    private static boolean zipName(Path path) {
        return path.getFileName() != null && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    private static Run legacy(ReportArchive archive, String prefix) {
        return new Run(null, archive.runId(), "", null, 0, "LEGACY", archive.failures(), archive.totals(),
                List.of(new Shard(0, prefix + "index.html")), List.of(), List.of(), archive.legacyInvocations());
    }

    private record Observed(String group, LinkedCase test) {}
    private record CaseInCohort(Cohort cohort, ReportArchive.CaseKey id) {}

    private static List<Change> compare(List<Run> runs) {
        var observed = new HashMap<CaseInCohort, Observed>();
        var changes = new ArrayList<Change>();
        for (var run : runs) {
            for (var test : run.cases) {
                String current = test.result.status();
                if (current.equals("SKIP")) continue;
                var key = new CaseInCohort(run.cohort, test.result.key());
                // A local export with no branch has no declared comparison baseline.
                var before = run.cohort.branch.isBlank() ? null : observed.put(key, new Observed(run.group, test));
                String state = before == null ? "" : before.test.result.status();
                String change = current.equals("FAIL") ? switch (state) {
                    case "PASS" -> "NEW";
                    case "FAIL" -> "RECURRING";
                    default -> "FIRST_OBSERVED";
                } : state.equals("FAIL") ? "FIXED" : "";
                if (!change.isEmpty()) {
                    changes.add(new Change(change, run.cohort, run.group, before == null ? null : before.group,
                            test, before == null ? null : before.test.report));
                }
            }
        }
        return changes;
    }

    private static void write(Path output, byte[] result, Map<ReportArchive, String> archives, byte[] history)
            throws IOException {
        String template;
        try (var input = ReportMerger.class.getResourceAsStream("global-report.html")) {
            if (input == null) throw new IOException("Missing global report template");
            template = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        String html = template.replace("{{DATA}}", Base64.getEncoder().encodeToString(result));
        var temp = Files.createTempFile(output.getParent(), ".ant-global-report-", ".tmp");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(temp))) {
                writeEntry(zip, "index.html", html.getBytes(StandardCharsets.UTF_8));
                writeEntry(zip, "global-result.json", result);
                if (history != null) writeEntry(zip, "history.json", history);
                for (var entry : archives.entrySet()) entry.getKey().copyTo(zip, entry.getValue());
            }
            Files.move(temp, output);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private static final class RunBuilder {
        private final Group group;
        private final String commit;
        private final int expected;
        private Instant startedAt;
        private int failures;
        private ReportArchive.Counts totals = new ReportArchive.Counts(0, 0, 0, 0, 0, 0);
        private final Map<Integer, Shard> shards = new TreeMap<>();
        private final Map<ReportArchive.CaseKey, LinkedCase> cases = new LinkedHashMap<>();

        RunBuilder(Group group, ReportArchive.Manifest manifest) {
            this.group = group;
            this.commit = manifest.commit();
            this.expected = manifest.expectedShards();
            this.startedAt = manifest.startedAt();
        }

        void add(ReportArchive archive, String prefix) throws IOException {
            var manifest = archive.manifest();
            String link = prefix + "index.html";
            int shard = manifest.shard();
            if (expected != manifest.expectedShards() || !commit.equals(manifest.commit())) {
                throw new IOException(archive.path().getFileName() + ": inconsistent commit or shard count within run");
            }
            if (shards.putIfAbsent(shard, new Shard(shard, link)) != null) {
                throw new IOException(archive.path().getFileName() + ": conflicting archives for shard " + shard);
            }
            for (var test : manifest.cases()) {
                if (cases.putIfAbsent(test.key(), new LinkedCase(test, link + "#" + test.anchor())) != null) {
                    throw new IOException(archive.path().getFileName() + ": the same case appears in multiple shards");
                }
            }
            if (manifest.startedAt().isBefore(startedAt)) startedAt = manifest.startedAt();
            failures = Math.addExact(failures, archive.failures());
            totals = totals.plus(archive.totals());
        }

        Run build() {
            var missing = new ArrayList<MissingShards>();
            int next = 1;
            for (int shard : shards.keySet()) {
                if (shard > next) missing.add(new MissingShards(next, shard - 1));
                next = shard + 1;
            }
            if (next <= expected) missing.add(new MissingShards(next, expected));
            String status;
            if (!missing.isEmpty()) status = "INCOMPLETE";
            else if (totals.failed() > 0 || failures > 0) status = "FAIL";
            else status = totals.passed() > 0 ? "PASS" : "SKIP";
            return new Run(group.cohort, group.label, commit, startedAt.toString(), expected, status,
                    failures, totals, List.copyOf(shards.values()), List.copyOf(missing), List.copyOf(cases.values()), null);
        }
    }
}
