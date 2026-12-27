package ant.report;

import ant.event.AntEvent;
import ant.event.AntMask;
import com.fasterxml.jackson.core.JsonFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One HTML file per JUnit root. Only event metadata and artifact links enter the report. */
public final class AntReport implements AutoCloseable {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-z]+)}}");
    private final Path directory;
    private final boolean portableAssets;
    private final Map<Path, Path> assets = new LinkedHashMap<>();
    private record CaseKey(String id, String environment, String platform) {}
    private final Instant started = Instant.now();
    private final Map<CaseKey, List<Run>> cases = new LinkedHashMap<>();

    public AntReport(String directory) {
        this(directory, false);
    }

    /** Keep linked captures inside the report directory when exporting a single run. */
    public AntReport(String directory, boolean portableAssets) {
        if (directory.isBlank()) throw new IllegalArgumentException("Empty ant.report.directory");
        try {
            this.directory = Path.of(directory).toAbsolutePath().normalize();
        } catch (java.nio.file.InvalidPathException invalid) {
            throw new IllegalArgumentException("Invalid ant.report.directory");
        }
        this.portableAssets = portableAssets;
    }

    public synchronized Run begin(String id, String suite, String name, String environment, String row, int attempt) {
        return begin(id, suite, name, environment, "", row, attempt);
    }

    public synchronized Run begin(String id, String suite, String name, String environment, String platform,
                                  String row, int attempt) {
        Run run = new Run(AntMask.redact(suite), AntMask.redact(name), AntMask.redact(environment),
                AntMask.redact(row), AntMask.redact(platform), attempt);
        cases.computeIfAbsent(new CaseKey(id, environment, platform), key -> new ArrayList<>()).add(run);
        return run;
    }

    public static final class Run {
        private final String suite, name, environment, row, platform;
        private final Instant start = Instant.now();
        private Path media;
        private final int attempt;
        private final List<AntEvent> events = new ArrayList<>();
        private final Map<AntEvent, Path> stepImages = new IdentityHashMap<>();
        private Path artifacts;
        private String status = "FAIL";
        private long millis;

        private Run(String suite, String name, String environment, String row, String platform, int attempt) {
            this.platform = platform;
            this.suite = suite;
            this.name = name;
            this.environment = environment;
            this.row = row;
            this.attempt = attempt;
        }

        public void media(Path directory) { media = directory; }
        public void artifacts(Path path) { artifacts = path; }
        public void stepImage(AntEvent event, Path path) { stepImages.put(event, path); }

        public void accept(AntEvent event) {
            events.add(event);
            if (event.kind() == AntEvent.Kind.TEST) {
                status = event.status().name();
                millis = event.duration().toMillis();
            }
        }
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private String assetHref(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return "";
        if (portableAssets) path = copyAsset(path.toAbsolutePath().normalize());
        String href;
        try {
            href = directory.relativize(path.toAbsolutePath()).toString().replace('\\', '/')
                    .replace("%", "%25").replace(" ", "%20").replace("#", "%23").replace("?", "%3F");
        } catch (IllegalArgumentException differentDrive) {
            href = path.toUri().toASCIIString();
        }
        return escape(href);
    }

    private String link(Path path, String label) throws IOException {
        String href = assetHref(path);
        return href.isEmpty() ? "" : "<a class='artifact-link' href='" + href + "'>" + label + "</a>";
    }

    private Path copyAsset(Path source) throws IOException {
        Path existing = assets.get(source);
        if (existing != null) return existing;
        Path assetDirectory = Files.createDirectories(directory.resolve("assets"));
        Path copy = assetDirectory.resolve((assets.size() + 1) + "-" + source.getFileName());
        Files.copy(source, copy);
        assets.put(source, copy);
        return copy;
    }

    private static String badge(String status) {
        return "<b class='badge " + status + "'>" + status + "</b>";
    }

    private static String failureLabel(Run run) {
        return run.events.stream()
                .filter(event -> event.kind() != AntEvent.Kind.TEST && event.status() == AntEvent.Status.FAIL)
                .findFirst().map(event -> {
                    String action = (event.action() + " " + event.target()).strip();
                    if (event.steps().isEmpty() || event.steps().getLast().equals(action)) return action;
                    return event.steps().getLast() + " · " + action;
                }).orElse("Failure outside a test step");
    }

    private static String failureType(Run run) {
        return run.events.stream().filter(event -> event.kind() == AntEvent.Kind.TEST)
                .map(AntEvent::errorType).filter(type -> !type.isBlank()).findFirst().orElse("Unknown");
    }

    private static String caseTitle(String name, String suite) {
        int separator = Math.max(suite.lastIndexOf('.'), suite.lastIndexOf('$'));
        String prefix = suite.substring(separator + 1) + "-";
        String title = name.startsWith(prefix) ? name.substring(prefix.length()).replaceFirst("-row[0-9]+$", "") : name;
        title = title.replaceAll("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])", " ");
        return title.isEmpty() ? name : Character.toUpperCase(title.charAt(0)) + title.substring(1);
    }

    private void renderAttempt(StringBuilder html, Run run, String timelineId) throws IOException {
        boolean open = !run.status.equals("PASS");
        html.append("<section class='attempt'><div class='attempt-header'><h3>").append(badge(run.status))
                .append(" Attempt ").append(run.attempt).append(" <time>").append(run.millis).append(" ms</time>");
        if (run.artifacts != null) {
            html.append(link(run.artifacts.resolve("screenshot.png"), "Screenshot"))
                .append(link(run.artifacts.resolve("trace.zip"), "Trace"));
        }
        if (run.media != null) {
            try (var files = Files.list(run.media)) {
                for (Path path : files.sorted().toList()) {
                    String name = path.getFileName().toString();
                    if (name.endsWith(".webm") && Files.size(path) > 0) html.append(link(path, "Video"));
                    if (name.matches("visual-[0-9]+")) {
                        html.append("<span>").append(name.substring(7)).append("</span>")
                                .append(link(path.resolve("expected.png"), "Expected"))
                                .append(link(path.resolve("actual.png"), "Actual"))
                                .append(link(path.resolve("diff.png"), "Difference"));
                    }
                }
            }
        }
        html.append("</h3><button class='timeline-toggle' type='button' aria-expanded='").append(open)
                .append("' aria-controls='").append(timelineId).append("'>")
                .append(open ? "Hide timeline" : "Show timeline").append("</button></div>")
                .append("<div class='attempt-content' id='").append(timelineId).append("'")
                .append(open ? "" : " hidden").append("><div class='timeline'>");
        if (run.status.equals("FAIL")) {
            html.append("<div class='attempt-failure'><strong>").append(escape(failureLabel(run)))
                    .append("</strong><code>").append(escape(failureType(run))).append("</code></div>");
        }
        for (var e : run.events) {
            if (e.status() == AntEvent.Status.START) continue;
            int depth = e.steps().size() - (e.kind() == AntEvent.Kind.STEP ? 1 : 0);
            long offset = Math.max(0, Duration.between(run.start, e.timestamp()).toMillis());
            html.append("<div class='event' data-outcome='").append(e.status()).append("'><span class='event-position'>+")
                .append(offset).append(" ms<small>").append(e.kind()).append("</small></span>")
                .append("<div class='event-description' style='--depth:").append(Math.clamp(depth, 0, 5)).append("'>")
                .append(escape((e.action() + " " + e.target()).strip()))
                .append(e.errorType().isBlank() ? "" : " <code>" + escape(e.errorType()) + "</code>")
                .append(run.stepImages.containsKey(e) ? link(run.stepImages.get(e), "Step screenshot") : "")
                .append("</div>")
                .append(badge(e.status().name())).append("<time>").append(e.duration().toMillis())
                .append(" ms</time></div>");
        }
        html.append("</div>");
        if (run.status.equals("FAIL") && run.artifacts != null) {
            String screenshot = assetHref(run.artifacts.resolve("screenshot.png"));
            if (!screenshot.isEmpty()) {
                html.append("<figure class='capture'><a href='").append(screenshot)
                        .append("'><img src='").append(screenshot)
                        .append("' alt='Screenshot at the time of failure' loading='lazy'></a>")
                        .append("<figcaption>Failure screenshot · Open full size</figcaption></figure>");
            }
        }
        html.append("</div></section>");
    }

    @Override public synchronized void close() throws IOException {
        Files.createDirectories(directory);
        var rows = new StringBuilder();
        var failureRows = new StringBuilder();
        var logicalCases = new ArrayList<ReportCase>();
        var keys = new ArrayList<String>();
        var groups = new TreeMap<String, int[]>();
        var environments = new TreeSet<String>();
        var platforms = new TreeSet<String>();
        var suites = new TreeSet<String>();
        int recovered = 0;
        int passed = 0, skipped = 0, retries = 0;
        long millis = 0;
        int caseNumber = 0;
        for (var entry : cases.entrySet()) {
            var history = entry.getValue();
            history.sort(Comparator.comparingInt(run -> run.attempt));
            var last = history.getLast();
            String caseId = "case-" + ++caseNumber;
            String name = last.name.replaceFirst("-attempt[0-9]+$", "");
            String title = caseTitle(name, last.suite);
            String environment = last.environment.isBlank() ? "Default" : last.environment;
            String platform = last.platform.isBlank() ? "—" : last.platform;
            environments.add(environment);
            if (!last.platform.isBlank()) platforms.add(last.platform);
            suites.add(last.suite);
            boolean flaky = last.status.equals("PASS") && history.stream().anyMatch(run -> run.status.equals("FAIL"));
            String label = environment + (last.platform.isEmpty() ? "" : " · " + last.platform);
            keys.add(entry.getKey().id() + "|" + label);
            int[] group = groups.computeIfAbsent(label, key -> new int[2]);
            group[1]++;
            if (last.status.equals("PASS")) {
                group[0]++;
                if (flaky) recovered++;
            }
            if (last.status.equals("PASS")) passed++;
            if (last.status.equals("SKIP")) skipped++;
            retries += history.size() - 1;
            long total = history.stream().mapToLong(r -> r.millis).sum();
            millis += total;
            String errorType = last.status.equals("FAIL") ? failureType(last) : "";
            if (portableAssets) {
                logicalCases.add(new ReportCase(entry.getKey().id(), title, last.suite, environment, last.platform,
                        last.status, history.size(), flaky, total, errorType, caseId));
            }
            if (!errorType.isEmpty()) {
                failureRows.append("<li><div><a class='case-link' href='#").append(caseId).append("'>")
                        .append(escape(title)).append("</a><span>").append(escape(failureLabel(last)))
                        .append("</span></div><code>").append(escape(errorType)).append("</code><time>")
                        .append(history.size()).append(history.size() == 1 ? " attempt · " : " attempts · ")
                        .append(total).append(" ms</time></li>");
            }
            rows.append("<details class='case' id='").append(caseId).append("' data-ms='").append(total)
                .append("' data-retry='").append(history.size() > 1)
                .append("' data-flaky='").append(flaky).append("' data-platform='").append(escape(last.platform))
                .append("' data-status='").append(last.status).append("'")
                .append(" data-error='").append(escape(errorType)).append("'")
                .append(" data-name='").append(escape(name)).append("'><summary>")
                .append("<span class='case-name'><strong>").append(escape(title)).append("</strong><small>")
                .append(escape(last.suite + " · " + environment + (last.row.isBlank() ? "" : " · " + last.row)))
                .append("</small></span><span class='case-status'>").append(badge(last.status))
                .append(flaky ? " <small class='recovered'>After retry</small>" : "")
                .append("</span><span class='case-platform'>").append(escape(platform)).append("</span><time>")
                .append(total).append(" ms</time></summary><div class='attempts'>");
            for (Run run : history) renderAttempt(rows, run, caseId + "-attempt-" + run.attempt);
            rows.append("</div></details>");
        }
        String template;
        try (var input = AntReport.class.getResourceAsStream("report.html")) {
            template = new String(Objects.requireNonNull(input).readAllBytes(), StandardCharsets.UTF_8);
        }
        var breakdown = new StringBuilder();
        groups.forEach((label, counts) -> breakdown.append("<div class='line'><span>").append(escape(label))
                .append("</span><progress max='").append(counts[1]).append("' value='").append(counts[0])
                .append("'></progress><strong>").append(counts[0]).append("/").append(counts[1]).append("</strong></div>"));
        Path output = Files.createTempFile(directory, "run-", ".html");
        String bars = ReportHistory.chart(directory, output, keys, passed, portableAssets);
        int failed = cases.size() - passed - skipped;
        String runId = portableAssets ? directory.getParent().getFileName().toString()
                : output.getFileName().toString().replace(".html", "");
        Map<String, Object> fields = new HashMap<>(Map.of("total", cases.size(), "passed", passed, "failed", failed,
                "skipped", skipped, "recovered", recovered, "retries", retries));
        fields.put("runid", escape(runId));
        fields.put("date", DATE.format(started));
        fields.put("duration", millis + " ms");
        fields.put("state", failed > 0 ? badge("FAIL") : passed > 0 ? badge("PASS") : badge("SKIP"));
        fields.put("context", runContext(suites, environments, platforms));
        fields.put("failures", failureRows.isEmpty() ? "<div class='empty-failure'>No failed cases.</div>"
                : "<ul class='failure-list'>" + failureRows + "</ul>");
        fields.put("groups", breakdown.isEmpty() ? "No case data." : breakdown);
        fields.put("history", portableAssets ? "" : "<section class='panel history'><h2>Recent comparable runs</h2>"
                + "<div class='bars'>" + bars + "</div></section>");
        fields.put("cases", rows);
        String html = PLACEHOLDER.matcher(template).replaceAll(match ->
                Matcher.quoteReplacement(Objects.requireNonNull(fields.get(match.group(1))).toString()));
        if (portableAssets) {
            writeCases(logicalCases);
            Files.writeString(directory.resolve("dashboard-summary.json"), """
                    {"total":%d,"passed":%d,"failed":%d,"skipped":%d,"recovered":%d,"retries":%d,"durationMs":%d}
                    """.formatted(cases.size(), passed, failed, skipped, recovered, retries, millis));
        }
        Files.writeString(output, html);
        // Concurrent roots keep distinct run files and serialize index updates.
        synchronized (AntReport.class) {
            Files.writeString(directory.resolve("index.html"), html);
        }
        System.out.println("[AntReport] " + AntMask.redact(output.toString()));
    }

    private void writeCases(List<ReportCase> logicalCases) throws IOException {
        try (var output = Files.newOutputStream(directory.resolve("dashboard-cases.json"));
             var json = new JsonFactory().createGenerator(output)) {
            json.writeStartArray();
            for (var entry : logicalCases) {
                json.writeStartObject();
                json.writeStringField("id", AntMask.redact(entry.id()));
                json.writeStringField("name", entry.name());
                json.writeStringField("suite", entry.suite());
                json.writeStringField("environment", entry.environment());
                json.writeStringField("platform", entry.platform());
                json.writeStringField("status", entry.status());
                json.writeNumberField("attempts", entry.attempts());
                json.writeBooleanField("recovered", entry.recovered());
                json.writeNumberField("durationMs", entry.durationMs());
                json.writeStringField("errorType", entry.errorType());
                json.writeStringField("anchor", entry.anchor());
                json.writeEndObject();
            }
            json.writeEndArray();
        }
    }

    private record ReportCase(String id, String name, String suite, String environment, String platform,
                              String status, int attempts, boolean recovered, long durationMs,
                              String errorType, String anchor) {}

    private static String runContext(Set<String> suites, Set<String> environments, Set<String> platforms) {
        String result = contextLine("Suite", suites) + contextLine("Environment", environments)
                + contextLine("Platform", platforms);
        String commit = System.getenv("GITHUB_SHA");
        if (commit == null || !commit.matches("[0-9a-fA-F]{40,64}")) return result;
        String branch = AntMask.redact(Objects.requireNonNullElse(System.getenv("GITHUB_REF_NAME"), ""));
        return result + "<div><dt>CI commit</dt><dd><code>" + commit.substring(0, 7) + "</code> "
                + escape(branch) + "</dd></div>";
    }

    private static String contextLine(String label, Set<String> values) {
        if (values.isEmpty()) return "";
        String value = values.size() <= 3 ? String.join(", ", values) : values.size() + " entries";
        return "<div><dt>" + label + "</dt><dd>" + escape(value) + "</dd></div>";
    }
}
