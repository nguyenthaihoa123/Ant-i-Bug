package ant.junit;

import ant.config.AntConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.reporting.ReportEntry;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.*;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Explicit Surefire entry point. Subclass as AntExecution in the consuming test module. */
public abstract class AntRunner {
    static final String REPORT = "ant.runner.report";
    static final String CASES = "ant.runner.cases";
    static final String ID = "ant.runner.id";

    @Test
    public final void runSelectedTests() throws IOException {
        var options = AntSelection.parse(System.getProperties());
        var root = Path.of("target", "ant-runs", options.folder());
        var latest = root.resolve("failed.txt");
        Set<String> previous = options.rerun() ? new HashSet<>(Files.readAllLines(latest)) : Set.of();
        if (options.rerun()) previous.removeIf(String::isBlank);
        var output = Files.createTempDirectory(Files.createDirectories(root), "run-");
        var startedAt = Instant.now();
        var request = LauncherDiscoveryRequestBuilder.request()
                .configurationParameter(REPORT, output.resolve("report").toAbsolutePath().toString());
        if (!previous.isEmpty()) request.configurationParameter(CASES, String.join("\n", previous));
        if (!options.tags().isEmpty()) request.filters(TagFilter.includeTags(List.copyOf(options.tags())));
        if (!options.excludedTags().isEmpty()) request.filters(TagFilter.excludeTags(List.copyOf(options.excludedTags())));
        if (options.rerun()) {
            request.filters((PostDiscoveryFilter) descriptor -> {
                if (descriptor.getSource().orElse(null) instanceof MethodSource method) {
                    String key = key(method);
                    return FilterResult.includedIf(previous.contains(method.getClassName()) || previous.contains(key)
                            || previous.stream().anyMatch(id -> id.startsWith(key + "/")));
                }
                return FilterResult.included("container");
            });
        }
        Path classes = Path.of("target", "test-classes");
        try (var paths = Files.walk(classes)) {
            var discovered = paths.filter(Files::isRegularFile).map(classes::relativize).map(Path::toString)
                    .filter(name -> name.endsWith("Test.class") && !name.contains("$"))
                    .map(name -> name.substring(0, name.length() - 6).replace(java.io.File.separatorChar, '.'))
                    .toList();
            request.selectors(options.select(discovered).stream().map(DiscoverySelectors::selectClass).toList());
        }
        var failures = new Failures();
        String resultFile = System.getenv("ANT_CLI_RESULT_FILE");
        var machineResults = new MachineResults(failures);
        var summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(request.build(), summary, failures, machineResults);
        var results = summary.getSummary();
        String counts = "started=" + results.getTestsStartedCount() + " passed=" + results.getTestsSucceededCount()
                + " aborted=" + results.getTestsAbortedCount() + " skipped=" + results.getTestsSkippedCount()
                + " failures=" + results.getTotalFailureCount();
        System.out.println("[AntRunner] " + output + " " + counts);
        Files.writeString(output.resolve("summary.txt"), counts + System.lineSeparator());
        Files.write(output.resolve("failed.txt"), failures.failed);
        var report = output.resolve("report/index.html");
        var run = new RunResult(
                output.getFileName().toString(), options.folder(),
                results.getTestsStartedCount(), results.getTestsSucceededCount(),
                results.getTestsAbortedCount(), results.getTestsSkippedCount(), results.getTotalFailureCount(),
                Files.isRegularFile(report) ? report.toString().replace('\\', '/') : null,
                List.copyOf(machineResults.cases.values()));
        var mapper = new ObjectMapper();
        if (resultFile != null) mapper.writeValue(Path.of(resultFile).toFile(), run);
        if (run.report() != null) {
            var portableRun = mapper.<ObjectNode>valueToTree(run);
            portableRun.put("report", "index.html");
            var portableResult = mapper.createObjectNode().put("schemaVersion", 1);
            portableResult.set("run", portableRun);
            portableResult.set("dashboard", mapper.readTree(report.resolveSibling("dashboard-summary.json").toFile()));
            portableResult.set("manifest", ReportManifest.create(mapper, options, AntConfig.load(getClass()),
                    run.runId(), startedAt,
                    mapper.readTree(report.resolveSibling("dashboard-cases.json").toFile())));
            writeReportZip(output, report, mapper.writeValueAsBytes(portableResult));
        }
        if (results.getTestsStartedCount() == 0 && results.getTotalFailureCount() == 0) {
            if (!options.allowEmpty()) throw new AssertionError("No tests selected. Check suite, tags, shard and rerun");
            return;
        }
        Files.write(latest, failures.failed);
        if (results.getTotalFailureCount() != 0) {
            throw new AssertionError("Ant run failed. See " + output + " and failed.txt");
        }
    }

    private static void writeReportZip(Path output, Path report, byte[] result) throws IOException {
        Path archive = output.resolve("ant-report.zip");
        Path temporary = Files.createTempFile(output, ".ant-report-", ".tmp");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                zip.putNextEntry(new ZipEntry("index.html"));
                Files.copy(report, zip);
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("result.json"));
                zip.write(result);
                zip.closeEntry();

                Path assets = report.resolveSibling("assets");
                if (Files.isDirectory(assets)) {
                    try (var files = Files.list(assets)) {
                        for (Path file : files.sorted().toList()) {
                            zip.putNextEntry(new ZipEntry("assets/" + file.getFileName()));
                            Files.copy(file, zip);
                            zip.closeEntry();
                        }
                    }
                }
            }
            Files.move(temporary, archive);
            System.out.println("[AntReport] ZIP: " + archive);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String key(MethodSource method) {
        return method.getClassName() + "#" + method.getMethodName();
    }

    private record RunResult(String runId, String shard, long started, long passed, long aborted, long skipped,
                             long failures, String report, List<CaseResult> cases) {}

    private record CaseResult(String id, String status, Long durationMs) {}

    private static final class MachineResults implements TestExecutionListener {
        private final Failures failures;
        private final Map<String, Long> starts = new ConcurrentHashMap<>();
        private final Map<String, CaseResult> cases = new java.util.concurrent.ConcurrentSkipListMap<>();

        MachineResults(Failures failures) {
            this.failures = failures;
        }

        @Override public void executionStarted(TestIdentifier test) {
            if (test.isTest()) starts.put(test.getUniqueId(), System.nanoTime());
        }

        @Override public void executionSkipped(TestIdentifier test, String reason) {
            record(test, "SKIPPED", null);
        }

        @Override public void executionFinished(TestIdentifier test, TestExecutionResult result) {
            Long start = starts.remove(test.getUniqueId());
            record(test, result.getStatus().name(), start == null ? null : (System.nanoTime() - start) / 1_000_000);
        }

        private void record(TestIdentifier test, String status, Long elapsed) {
            if (!test.isTest() || !(test.getSource().orElse(null) instanceof MethodSource method)) return;
            var testId = test.getUniqueId();
            cases.put(testId, new CaseResult(failures.cases.getOrDefault(testId, key(method)), status, elapsed));
        }
    }

    private static final class Failures implements TestExecutionListener {
        final Map<String, String> cases = new ConcurrentHashMap<>();
        final Set<String> failed = new ConcurrentSkipListSet<>();

        @Override public void reportingEntryPublished(TestIdentifier test, ReportEntry entry) {
            String id = entry.getKeyValuePairs().get(ID);
            if (id != null) cases.put(test.getUniqueId(), id);
        }

        @Override public void executionFinished(TestIdentifier test, org.junit.platform.engine.TestExecutionResult result) {
            if (result.getStatus() != org.junit.platform.engine.TestExecutionResult.Status.FAILED) return;
            var source = test.getSource().orElse(null);
            if (source instanceof MethodSource method) failed.add(cases.getOrDefault(test.getUniqueId(), key(method)));
            else if (source instanceof ClassSource type) failed.add(type.getClassName());
        }
    }
}
