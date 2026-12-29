package ant.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

public final class AntCli {
    private static final Pattern SUITE = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)*");
    private static final Pattern TAG = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9_.-]*");
    private static final String HELP = """
            ant-cli help | version
            ant-cli init <directory>
            ant-cli report merge <directory> [--out=<file.zip>] [--history=<collection.json>] [--expect-scopes=A,B]
            ant-cli generate <page|component|test> <Name> <directory>
            ant-cli test <directory> [--suite=A,B] [--exclude-suite=A] [--tags=smoke]
                         [--exclude-tags=slow] [--shard=1/2] [--rerun] [--allow-empty]
                         [--parallel] [--threads=2] [--browsers=chromium,firefox,webkit] [--json]
            Use a class stem such as Orders. Generation creates missing companion classes.
            """;
    private static final Map<String, String> OPTIONS = Map.of(
            "suite", "suite", "exclude-suite", "excludeSuite", "tags", "tags", "exclude-tags", "excludeTags",
            "shard", "shard", "rerun", "rerun", "allow-empty", "allowEmpty", "parallel", "parallel",
            "threads", "threadCount", "browsers", "browsers");

    private AntCli() {}

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String... args) {
        try {
            if (args.length == 0 || args.length == 1 && Set.of("help", "--help", "-h").contains(args[0])) {
                System.out.print(HELP);
            } else if (args.length == 1 && Set.of("version", "--version").contains(args[0])) {
                System.out.println("ant-cli " + version());
            } else if (args.length == 2 && args[0].equals("init")) {
                Scaffold.init(Scaffold.root(args[1]));
            } else if (args.length >= 3 && args[0].equals("report") && args[1].equals("merge")) {
                mergeReports(args);
            } else if (args.length == 4 && args[0].equals("generate")) {
                Scaffold.generate(Scaffold.project(args[3]), args[1], args[2]);
            } else if (args.length >= 2 && args[0].equals("test")) {
                Path project = Scaffold.project(args[1]);
                var options = Arrays.asList(args).subList(2, args.length);
                boolean json = options.contains("--json");
                if (Collections.frequency(options, "--json") > 1) {
                    throw new IllegalArgumentException("Duplicate --json option");
                }
                var command = command(options.stream().filter(option -> !option.equals("--json")).toArray(String[]::new));
                var builder = new ProcessBuilder(command).directory(project.toFile());
                if (json) return runWithJson(builder);
                return builder.inheritIO().start().waitFor();
            } else {
                throw new IllegalArgumentException("Unknown command or missing arguments. Run ant-cli help");
            }
            return 0;
        } catch (IOException | IllegalArgumentException error) {
            System.err.println("ant-cli: " + error.getMessage());
            return 2;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return 130;
        }
    }

    private static void mergeReports(String[] args) throws IOException {
        var options = new HashMap<String, String>();
        for (int index = 3; index < args.length; index++) {
            var pair = args[index].split("=", 2);
            if (pair.length != 2 || pair[1].isBlank() || !Set.of("--out", "--history", "--expect-scopes").contains(pair[0])
                    || options.putIfAbsent(pair[0], pair[1]) != null) {
                throw new IllegalArgumentException("Expected --out, --history or --expect-scopes once, with a value");
            }
        }
        Path output = Path.of(options.getOrDefault("--out", "ant-global-report.zip"));
        Path history = options.containsKey("--history") ? Path.of(options.get("--history")) : null;
        var expectedScopes = new TreeSet<String>();
        if (options.containsKey("--expect-scopes")) {
            for (String scope : options.get("--expect-scopes").split(",", -1)) {
                if (!TAG.matcher(scope).matches() || !expectedScopes.add(scope)) {
                    throw new IllegalArgumentException("Expected unique comma-separated report scopes");
                }
            }
        }
        ReportMerger.merge(Path.of(args[2]), output, history, expectedScopes);
        System.out.println(output.toAbsolutePath().normalize());
    }

    private static int runWithJson(ProcessBuilder builder) throws IOException, InterruptedException {
        Path result = Files.createTempFile("ant-cli-", ".json");
        try {
            builder.environment().put("ANT_CLI_RESULT_FILE", result.toString());
            var process = builder.redirectErrorStream(true).start();
            int mavenExit;
            try (var output = process.getInputStream()) {
                output.transferTo(System.err);
                mavenExit = process.waitFor();
            } finally {
                if (process.isAlive()) process.destroy();
            }
            String run = Files.readString(result).strip();
            if (run.isEmpty()) {
                System.err.println("ant-cli: Maven did not return an Ant run result");
                System.out.printf("{\"schemaVersion\":1,\"mavenExitCode\":%d,\"run\":null}%n", mavenExit);
                return mavenExit == 0 ? 2 : mavenExit;
            }
            System.out.printf("{\"schemaVersion\":1,\"mavenExitCode\":%d,\"run\":%s}%n", mavenExit, run);
            return mavenExit;
        } finally {
            Files.deleteIfExists(result);
        }
    }

    static String version() throws IOException {
        try (var input = AntCli.class.getResourceAsStream("/ant-version.txt")) {
            if (input == null) throw new IOException("Missing CLI version resource");
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
        }
    }

    static List<String> command(String[] args) {
        var command = new ArrayList<String>();
        if (java.io.File.separatorChar == '\\') command.addAll(List.of("cmd.exe", "/d", "/c", "mvn.cmd"));
        else command.add("mvn");
        command.addAll(List.of("-B", "-ntp", "test", "-Dtest=AntExecution"));
        var seen = new HashSet<String>();
        for (String option : args) {
            if (!option.startsWith("--")) throw new IllegalArgumentException("Expected --option=value");
            var pair = option.substring(2).split("=", 2);
            String key = pair[0];
            if (!OPTIONS.containsKey(key) || !seen.add(key)) throw new IllegalArgumentException("Unknown or duplicate option. Run ant-cli help");
            boolean flag = Set.of("rerun", "allow-empty", "parallel").contains(key);
            String value = pair.length == 2 ? pair[1] : flag ? "true" : "";
            boolean valid = switch (key) {
                case "rerun", "allow-empty", "parallel" -> value.matches("true|false");
                case "threads" -> value.matches("[1-9][0-9]{0,4}");
                case "browsers" -> value.matches("(?:chromium|firefox|webkit)(?:,(?:chromium|firefox|webkit))*");
                case "shard" -> value.matches("[1-9][0-9]{0,5}/[1-9][0-9]{0,5}")
                        && Integer.parseInt(value.split("/")[0]) <= Integer.parseInt(value.split("/")[1]);
                case "suite", "exclude-suite", "tags", "exclude-tags" -> {
                    var syntax = key.endsWith("suite") ? SUITE : TAG;
                    var names = Arrays.stream(value.split(",", -1)).map(String::strip).toList();
                    value = String.join(",", names);
                    yield names.stream().allMatch(syntax.asMatchPredicate());
                }
                default -> false;
            };
            if (!valid) throw new IllegalArgumentException("Invalid value for --" + key);
            command.add("-Dant." + OPTIONS.get(key) + "=" + value);
        }
        return command;
    }
}
