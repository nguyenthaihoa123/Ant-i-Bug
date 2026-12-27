package ant.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Compare runs of the same suite, environment and browsers, regardless of execution order. */
final class ReportHistory {
    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private ReportHistory() {}

    static String chart(Path directory, Path output, List<String> keys, int passed, boolean singleRun) throws IOException {
        long now = System.currentTimeMillis();
        if (singleRun) {
            var current = new StringBuilder();
            bar(current, "index.html", passed, keys.size(), now);
            return current.toString();
        }
        Collections.sort(keys);
        String group = UUID.nameUUIDFromBytes(String.join("\n", keys)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        Path folder = Files.createDirectories(directory.resolve("history").resolve(group));
        StringBuilder chart = new StringBuilder();
        try (var files = Files.list(folder)) {
            var recent = files.filter(f -> f.getFileName().toString().matches("[0-9]+-run-[0-9]+[.]count"))
                    .sorted(Comparator.reverseOrder()).limit(9).toList();
            for (Path file : recent.reversed()) {
                String name = file.getFileName().toString();
                int split = name.indexOf('-');
                String report = name.substring(split + 1).replace(".count", ".html");
                if (!Files.isRegularFile(directory.resolve(report))) continue;
                try {
                    int count = Integer.parseInt(Files.readString(file).strip());
                    if (count >= 0 && count <= keys.size()) bar(chart, report, count, keys.size(),
                            Long.parseLong(name.substring(0, split)));
                } catch (NumberFormatException ignored) {
                    // An incomplete entry must not prevent the current result from rendering.
                }
            }
        }
        bar(chart, output.getFileName().toString(), passed, keys.size(), now);
        Files.writeString(folder.resolve(now + "-" + output.getFileName().toString().replace(".html", ".count")),
                Integer.toString(passed));
        return chart.toString();
    }

    private static void bar(StringBuilder html, String file, int passed, int total, long time) {
        int rate = total == 0 ? 0 : Math.round(100f * passed / total);
        String label = LABEL.format(Instant.ofEpochMilli(time));
        html.append("<a class='bar' href='").append(file).append("' title='").append(label)
                .append(" · ").append(passed).append("/").append(total).append("'>")
                .append(rate).append("%<i style='height:").append(rate * 0.68).append("px'></i>")
                .append("<small>").append(label.substring(6, 11)).append("</small></a>");
    }
}
