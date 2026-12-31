package ant.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static ant.cli.ReportArchive.JSON;

final class CiReportHistory {
    private static final int WINDOW_DAYS = 30;
    private static final ReportArchive.Counts ZERO = new ReportArchive.Counts(0, 0, 0, 0, 0, 0);

    record RunKey(String workflow, long runId, int attempt, String scope) {
        RunKey {
            if (scope == null) scope = "";
        }
        RunKey(String workflow, long runId, int attempt) {
            this(workflow, runId, attempt, "");
        }
    }
    record Source(RunKey key, String branch, String commit, String startedAt, String conclusion, int expectedShards) {}
    record Input(Source source, Map<Integer, String> archives) {}
    record Context(int schemaVersion, String repo, String branch, String asOf, List<Input> inputs, Snapshot previous) {}
    record SavedShard(int number, String digest, ReportMerger.Cohort cohort, int failures, ReportArchive.Counts counts,
                      List<ReportArchive.CaseResult> cases) {}
    record SavedRun(Source source, List<SavedShard> shards) {}
    record Snapshot(int schemaVersion, String repo, String branch, String asOf, List<SavedRun> runs) {}
    record CaseRow(ReportArchive.CaseResult test, String report, String change) {}
    record ShardRow(int number, String report) {}
    record RunRow(Source source, String status, ReportArchive.Counts totals, List<Integer> missingShards,
                  List<ShardRow> shards, List<CaseRow> cases) {}
    record Dashboard(String asOf, int windowDays, List<RunRow> runs) {}
    record Result(Snapshot snapshot, Dashboard dashboard) {}

    private record Entry(SavedRun run, Map<Integer, String> links) {}
    private record CaseIdentity(String workflow, ReportMerger.Cohort cohort, ReportArchive.CaseKey test) {}

    private CiReportHistory() {}

    static Result collect(Path path, Map<String, ReportMerger.Evidence> evidence) throws IOException {
        var context = JSON.readValue(path.toFile(), Context.class);
        if (context == null || context.schemaVersion != 1 || context.repo == null || context.branch == null
                || context.inputs == null || context.asOf == null) {
            throw new IOException("Invalid CI collection context");
        }
        Instant asOf = time(context.asOf);
        Instant cutoff = asOf.minus(WINDOW_DAYS, ChronoUnit.DAYS);
        var runs = new HashMap<RunKey, Entry>();
        var prior = context.previous;
        if (prior != null) {
            if (prior.schemaVersion != 1 || !context.repo.equals(prior.repo) || !context.branch.equals(prior.branch)
                    || time(prior.asOf).isAfter(asOf)) {
                throw new IOException("History snapshot does not match the collection scope or time");
            }
            for (var run : prior.runs) {
                if (inWindow(run.source, context.branch, cutoff, asOf)) {
                    runs.put(run.source.key, new Entry(run, Map.of()));
                }
            }
        }
        var received = new HashSet<RunKey>();
        for (var input : context.inputs) {
            var source = input.source;
            if (!received.add(source.key)) throw new IOException("Repeated source workflow run attempt");
            if (!inWindow(source, context.branch, cutoff, asOf)) continue;
            var existing = runs.get(source.key);
            runs.put(source.key, merge(context.repo, input, existing, evidence));
        }
        var ordered = new ArrayList<>(runs.values());
        ordered.sort(Comparator.comparing((Entry row) -> Instant.parse(row.run.source.startedAt))
                .thenComparing(row -> row.run.source.key.workflow)
                .thenComparingLong(row -> row.run.source.key.runId)
                .thenComparingInt(row -> row.run.source.key.attempt)
                .thenComparing(row -> row.run.source.key.scope));
        var snapshot = new Snapshot(1, context.repo, context.branch, context.asOf,
                ordered.stream().map(Entry::run).toList());
        var previousOutcomes = new HashMap<CaseIdentity, String>();
        var dashboard = new Dashboard(context.asOf, WINDOW_DAYS,
                ordered.stream().map(run -> render(run, previousOutcomes)).toList());
        return new Result(snapshot, dashboard);
    }

    private static Instant time(String value) throws IOException {
        try {
            return Instant.parse(value);
        } catch (DateTimeException error) {
            throw new IOException("Invalid CI collection timestamp");
        }
    }

    private static boolean inWindow(Source source, String branch, Instant cutoff, Instant asOf) throws IOException {
        if (!branch.equals(source.branch) || source.key.runId <= 0 || source.key.attempt <= 0
                || source.expectedShards < 1 || source.expectedShards > 999999) {
            throw new IOException("Invalid branch, run attempt or shard count in CI history");
        }
        Instant startedAt = time(source.startedAt);
        return !startedAt.isBefore(cutoff) && !startedAt.isAfter(asOf);
    }

    private static Entry merge(String repo, Input input, Entry existing, Map<String, ReportMerger.Evidence> evidence)
            throws IOException {
        var source = input.source;
        var shards = new TreeMap<Integer, SavedShard>();
        var links = new HashMap<Integer, String>();
        if (existing != null) {
            var prior = existing.run.source;
            if (!source.commit.equals(prior.commit) || source.expectedShards != prior.expectedShards) {
                throw new IOException("CI run attempt changed commit or shard count");
            }
            existing.run.shards.forEach(shard -> shards.put(shard.number, shard));
        }
        for (var file : input.archives.entrySet()) {
            int shard = file.getKey();
            var item = evidence.get(file.getValue());
            if (item == null) throw new IOException("Missing CI input ZIP " + file.getValue());
            var archive = item.archive();
            var manifest = archive.manifest();
            if (manifest == null || !repo.equals(manifest.project()) || !source.branch.equals(manifest.branch())
                    || !source.commit.equals(manifest.commit()) || manifest.shard() != shard
                    || manifest.expectedShards() != source.expectedShards
                    || (!source.key.scope.isEmpty() && !source.key.scope.equals(manifest.scope()))
                    || !manifest.group().equals(source.key.runId + "." + source.key.attempt)) {
                throw new IOException("Report manifest does not match workflow provenance " + file.getValue());
            }
            var priorShard = shards.get(shard);
            if (priorShard != null && !priorShard.digest.equals(archive.fingerprint())) {
                throw new IOException("Conflicting evidence for CI run " + source.key.runId + " shard " + shard);
            }
            var cohort = new ReportMerger.Cohort(manifest.project(), manifest.branch(), manifest.scope(),
                    manifest.environment(), manifest.browsers(), manifest.selection());
            shards.put(shard, new SavedShard(shard, archive.fingerprint(), cohort, archive.failures(),
                    archive.totals(), manifest.cases()));
            links.put(shard, item.prefix() + "index.html");
        }
        return new Entry(new SavedRun(source, List.copyOf(shards.values())), links);
    }

    private static RunRow render(Entry entry, Map<CaseIdentity, String> previousOutcomes) {
        var source = entry.run.source;
        var shards = new ArrayList<ShardRow>();
        var cases = new ArrayList<CaseRow>();
        var seen = new HashSet<Integer>();
        var totals = ZERO;
        boolean failed = false;
        for (var shard : entry.run.shards) {
            totals = totals.plus(shard.counts);
            failed |= shard.failures > 0 || shard.counts.failed() > 0;
            seen.add(shard.number);
            String report = entry.links.get(shard.number);
            shards.add(new ShardRow(shard.number, report));
            for (var test : shard.cases) {
                var key = new CaseIdentity(source.key.workflow, shard.cohort, test.key());
                String last = test.status().equals("SKIP") ? null : previousOutcomes.put(key, test.status());
                String change = null;
                if (test.status().equals("FAIL")) {
                    change = last == null ? "FIRST_OBSERVED" : last.equals("PASS") ? "NEW" : "RECURRING";
                } else if (test.status().equals("PASS") && "FAIL".equals(last)) {
                    change = "FIXED";
                }
                cases.add(new CaseRow(test, report == null ? null : report + "#" + test.anchor(), change));
            }
        }
        var missing = new ArrayList<Integer>();
        for (int shard = 1; shard <= source.expectedShards; shard++) {
            if (!seen.contains(shard)) missing.add(shard);
        }
        String status = seen.isEmpty() ? "UNAVAILABLE" : !missing.isEmpty() ? "INCOMPLETE"
                : failed ? "FAIL" : totals.passed() > 0 ? "PASS" : "SKIP";
        return new RunRow(source, status, totals, missing, shards, cases);
    }
}
