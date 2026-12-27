package ant.report;

import ant.event.AntEvent;
import ant.event.AntMask;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/** One HTML file per JUnit root. Only event metadata and artifact links enter the report. */
public final class AntReport implements AutoCloseable {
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

    private String link(Path path, String label) throws IOException {
        if (!Files.isRegularFile(path)) return "";
        if (portableAssets) path = copyAsset(path.toAbsolutePath().normalize());
        String href;
        try {
            href = directory.relativize(path.toAbsolutePath()).toString().replace('\\', '/')
                    .replace("%", "%25").replace(" ", "%20").replace("#", "%23").replace("?", "%3F");
        } catch (IllegalArgumentException differentDrive) {
            href = path.toUri().toASCIIString();
        }
        return "<a href='" + escape(href) + "'>" + label + " ↗</a>";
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
        return "<b class='" + status + "'>" + status + "</b>";
    }

    private void render(StringBuilder html, Run run) throws IOException {
        html.append("<h3>").append(badge(run.status)).append(" Lần ").append(run.attempt)
                .append(" · ").append(run.millis).append(" ms");
        if (run.artifacts != null) {
            html.append(link(run.artifacts.resolve("screenshot.png"), "Ảnh chụp"))
                .append(link(run.artifacts.resolve("trace.zip"), "Trace"));
        }
        if (run.media != null) {
            try (var files = Files.list(run.media)) {
                for (Path path : files.sorted().toList()) {
                    String name = path.getFileName().toString();
                    if (name.endsWith(".webm") && Files.size(path) > 0) html.append(link(path, "Video"));
                    if (name.matches("visual-[0-9]+")) {
                        html.append("<span>").append(name.substring(7)).append("</span>")
                                .append(link(path.resolve("expected.png"), "Mẫu"))
                                .append(link(path.resolve("actual.png"), "Thực tế"))
                                .append(link(path.resolve("diff.png"), "Khác biệt"));
                    }
                }
            }
        }
        html.append("</h3>");
        for (var e : run.events) {
            int depth = e.steps().size() - (e.kind() == AntEvent.Kind.STEP ? 1 : 0);
            long offset = Math.max(0, java.time.Duration.between(run.start, e.timestamp()).toMillis());
            html.append("<div class='event'><small>+").append(offset).append(" ms <br>").append(e.kind()).append("</small><span style='padding-left:")
                .append(16 * Math.max(0, depth)).append("px'>").append(escape(e.action() + " " + e.target()))
                .append(" <strong>").append(escape(e.errorType())).append("</strong>")
                .append(run.stepImages.containsKey(e) ? link(run.stepImages.get(e), "Ảnh bước") : "")
                .append("</span>")
                .append(badge(e.status().name())).append("<time>").append(e.duration().toMillis())
                .append(" ms</time></div>");
        }
    }

    @Override public synchronized void close() throws IOException {
        Files.createDirectories(directory);
        var rows = new StringBuilder();
        var keys = new ArrayList<String>();
        var errors = new TreeMap<String, Integer>();
        var groups = new TreeMap<String, int[]>();
        int recovered = 0;
        int passed = 0, skipped = 0, retries = 0;
        long millis = 0;
        for (var entry : cases.entrySet()) {
            var history = entry.getValue();
            history.sort(Comparator.comparingInt(run -> run.attempt));
            var last = history.getLast();
            boolean flaky = last.status.equals("PASS") && history.stream().anyMatch(run -> run.status.equals("FAIL"));
            String label = last.environment + (last.platform.isEmpty() ? "" : " · " + last.platform);
            keys.add(entry.getKey().id() + "|" + label);
            int[] group = groups.computeIfAbsent(label, key -> new int[2]);
            group[1]++;
            if (last.status.equals("PASS")) {
                group[0]++;
                if (flaky) recovered++;
            }
            if (last.status.equals("FAIL")) {
                String error = last.events.stream().filter(e -> e.kind() == AntEvent.Kind.TEST)
                        .map(AntEvent::errorType).filter(type -> !type.isBlank()).findFirst().orElse("Chưa rõ");
                errors.merge(error, 1, Integer::sum);
            }
            if (last.status.equals("PASS")) passed++;
            if (last.status.equals("SKIP")) skipped++;
            retries += history.size() - 1;
            long total = history.stream().mapToLong(r -> r.millis).sum();
            millis += total;
            rows.append("<details data-ms='").append(total).append("' data-retry='").append(history.size() > 1)
                .append("' data-flaky='").append(flaky).append("' data-platform='").append(escape(last.platform))
                .append("' data-status='").append(last.status).append("'")
                .append(last.status.equals("FAIL") ? " open" : "").append("><summary>")
                .append(badge(last.status)).append("<div><small>").append(escape(last.suite + " · " + label))
                .append("</small><br>").append(escape(last.name.replaceFirst("-attempt[0-9]+$", "")))
                .append(flaky ? " <b class='flaky'>Đạt sau lỗi</b> " : " ").append(escape(last.row)).append("</div><time>")
                .append(history.size() > 1 ? history.size() + " lần · " : "").append(total).append(" ms</time></summary>");
            for (Run run : history) render(rows, run);
            rows.append("</details>");
        }
        String template;
        try (var input = AntReport.class.getResourceAsStream("report.html")) {
            template = new String(Objects.requireNonNull(input).readAllBytes(), StandardCharsets.UTF_8);
        }
        var breakdown = new StringBuilder();
        groups.forEach((label, counts) -> breakdown.append("<div class='line'><span>").append(escape(label))
                .append("</span><progress max='").append(counts[1]).append("' value='").append(counts[0])
                .append("'></progress><strong>").append(counts[0]).append("/").append(counts[1]).append("</strong></div>"));
        var failures = new StringBuilder();
        errors.forEach((label, count) -> failures.append("<div class='line'><span>").append(escape(label))
                .append("</span><b class='FAIL'>").append(count).append("</b></div>"));
        Path output = Files.createTempFile(directory, "run-", ".html");
        String bars = ReportHistory.chart(directory, output, keys, passed, portableAssets);
        String html = template.replace("@total", "" + cases.size()).replace("@pass", "" + passed)
                .replace("@recovered", "" + recovered).replace("@bars", bars)
                .replace("@errors", failures.isEmpty() ? "Không có case lỗi" : failures)
                .replace("@groups", breakdown)
                .replace("@fail", "" + (cases.size() - passed - skipped)).replace("@skip", "" + skipped)
                .replace("@retries", "" + retries).replace("@duration", millis + " ms")
                .replace("@runId", output.getFileName().toString().replace(".html", ""))
                .replace("@date", started.toString()).replace("@cases", rows);
        Files.writeString(output, html);
        // Concurrent roots keep distinct run files and serialize index updates.
        synchronized (AntReport.class) {
            Files.writeString(directory.resolve("index.html"), html);
        }
        System.out.println("[AntReport] " + AntMask.redact(output.toString()));
    }
}
