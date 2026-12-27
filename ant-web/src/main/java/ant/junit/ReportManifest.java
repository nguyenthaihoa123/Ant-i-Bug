package ant.junit;

import ant.config.AntConfig;
import ant.event.AntMask;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

final class ReportManifest {
    private ReportManifest() {}

    static ObjectNode create(ObjectMapper mapper, AntSelection selection, AntConfig settings, String runId, Instant startedAt,
                             JsonNode cases) {
        String githubRun = setting("GITHUB_RUN_ID", "");
        String group = githubRun.isEmpty() ? runId : githubRun + "." + setting("GITHUB_RUN_ATTEMPT", "1");
        var manifest = mapper.createObjectNode().put("schemaVersion", 1)
                .put("project", setting("ANT_REPORT_PROJECT", setting("GITHUB_REPOSITORY", "Local project")))
                .put("branch", setting("ANT_REPORT_BRANCH", setting("GITHUB_REF_NAME", "")))
                .put("commit", setting("ANT_REPORT_COMMIT", setting("GITHUB_SHA", "")))
                .put("group", setting("ANT_REPORT_GROUP", group))
                .put("scope", setting("ANT_REPORT_SCOPE", setting("GITHUB_JOB", "")))
                .put("environment", settings.environment().isEmpty() ? "Default" : AntMask.redact(settings.environment()))
                .put("startedAt", startedAt.toString())
                .put("shard", selection.shard())
                .put("expectedShards", selection.total());
        var browsers = manifest.putArray("browsers");
        String primary = settings.getString("ant.browser", "chromium");
        String matrix = settings.getString("ant.browsers", "");
        Arrays.stream((primary + "," + matrix).split(",")).map(String::strip).filter(value -> !value.isEmpty())
                .map(value -> AntMask.redact(value.toUpperCase(Locale.ROOT))).distinct().sorted().forEach(browsers::add);
        var filters = manifest.putObject("selection").put("rerun", selection.rerun());
        addFilter(filters, "suites", selection.suites());
        addFilter(filters, "excludeSuites", selection.excluded());
        addFilter(filters, "tags", selection.tags());
        addFilter(filters, "excludeTags", selection.excludedTags());
        manifest.set("cases", cases);
        return manifest;
    }

    private static void addFilter(ObjectNode filters, String name, Set<String> values) {
        var array = filters.putArray(name);
        new TreeSet<>(values).forEach(value -> array.add(AntMask.redact(value)));
    }

    private static String setting(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : AntMask.redact(value.strip());
    }
}
