# Ant CLI

The CLI creates a standalone Maven project with a `WelcomeTest` example that uses a local HTML page and JSON data. You need JDK 21, Maven 3.9.9 on PATH, and a Chromium build compatible with the Playwright version used by `ant-web`. The sample disables automatic browser downloads. Run `test` only in trusted projects because Maven executes the project configuration.

## Run from the Ant Framework repository root

This PowerShell example uses a separate Maven repository. The `install` step needs network access if dependencies or plugins are missing. Use a new or empty sample directory for each run.

```powershell
$repo = Join-Path (Get-Location).Path 'target/ant-local-repo'
mvn -B -ntp -f ant-reactor.xml "-Dmaven.repo.local=$repo" install "-Dtest=AntCliTest" "-Dsurefire.failIfNoSpecifiedTests=false"
if ($LASTEXITCODE) { throw 'Maven install failed' }
$jar = Join-Path $repo 'ant/ant-cli/1.0.0/ant-cli-1.0.0.jar'
$sample = 'target/My Ant sample'
java -jar $jar help
java -jar $jar version
java -jar $jar init "$sample"
if ($LASTEXITCODE) { throw 'Choose a fresh sample directory' }
foreach ($kind in 'component','page','test') {
    java -jar $jar generate $kind Orders "$sample"
    if ($LASTEXITCODE) { throw "Cannot generate $kind" }
}
$previous = $env:MAVEN_ARGS
try {
    $env:MAVEN_ARGS = '-o "-Dmaven.repo.local=' + $repo + '"'
    java -jar $jar test "$sample" --tags=smoke --parallel --threads=2
    if ($LASTEXITCODE) { throw 'Sample test failed' }
} finally {
    $env:MAVEN_ARGS = $previous
}
```

## Generate code and rerun tests

- Use a class stem such as `Orders`. Start with an uppercase ASCII letter and use at most 80 ASCII letters, digits, or underscores. Avoid Windows device names, paths containing `..`, links, and junctions.
- `generate test Orders` creates `OrdersTest` under `src/test/java/demo`, `@AntData` data in `src/test/resources/data/Orders.json`, and any missing Page and Component classes. The CLI keeps existing companion classes and refuses to overwrite the target file.
- `test` calls `mvn -B -ntp test -Dtest=AntExecution`. In the `try` block above, you can add `--suite=WelcomeTest,OrdersTest`, `--exclude-suite=OrdersTest`, `--exclude-tags=slow`, `--shard=1/2`, or `--browsers=chromium,firefox,webkit` if those browsers are installed.
- `--suite` and `--exclude-suite` take simple or fully qualified class names, such as `demo.OrdersTest,WelcomeTest`. Each dot-separated part starts with an ASCII letter or `_` and can include digits afterward. Tags can contain hyphens, as in `smoke-fast`. Invalid syntax exits with code 2 before Maven starts. If a syntactically valid `--suite` names a missing class, the runner reports it and the CLI returns Maven's failure code.
- After fixing a failure, add `--rerun` to the same command in the same project and shard. Shard numbering starts at 1. Use `--allow-empty` when an empty selection is intentional. See [test selection and rerun behavior](../ant-web/README.md).
- Surefire counts the enclosing `AntExecution` class. Find the actual case counts in `target/ant-runs/shard-*/run-*/summary.txt` and the HTML report at `report/index.html` within the same sample run directory.
- The CLI returns 0 on success, 2 for invalid arguments or file operations, and 130 if interrupted while waiting. When Maven completes, the CLI returns its exit code.

## Read test results from an agent or CI

Add `--json` to `test` with a CLI and Ant Web runner built from the same source revision. Standard output contains a single JSON document after Maven exits. Maven diagnostics go to standard error. A command that Maven starts keeps Maven's exit code, except that a successful Maven invocation with no result exits 2.

- `schemaVersion` identifies the JSON format. The first version is `1`.
- `mavenExitCode` records Maven's process exit code. A nonzero value fails the command even if cases were recorded.
- `run` contains the run ID, shard, counts, case statuses, and the project-relative `report` path. The counts describe all tests and container failures reported by JUnit. The case list records individual method invocations, including retry attempts, without displaying fixture values or exception messages. A case can appear more than once when retried. `report` is null if Ant did not write an HTML dashboard.
- A null `run` means Maven did not provide a runner result. Check stderr for the cause. Argument and project validation errors are reported on stderr before Maven starts.

## Run the Web and API agent demo

Use JDK 21, Maven, Python 3, and the Playwright Chromium build used by this project. From the repository root, build this checkout into your local Maven repository, then run the demo from a POSIX shell.

```sh
mvn -B -ntp -f ant-reactor.xml -DskipTests install
sh ci/agent-demo.sh
```

The demo runs two cases against the local orders fixture. One creates an order through the API, confirms it in the browser, and verifies the database and API state. The other verifies the unauthenticated response and the API-only order flow. Open the HTML dashboard path printed by the script. Each run retains its JSON at `target/ant-agent-demo-*/result.json` and packages the dashboard alongside it. The GitHub Actions workflow runs this same script and retains the synthetic demo bundle.

## Package and verify a release

1. Align the CLI and framework POM versions with the IntelliJ descriptor. The packaged CLI uses its POM version for the generated `ant:ant-framework-web` dependency. The generated project's own version is `1.0.0-SNAPSHOT`.
2. Run the release tests, package the artifacts, and install them into a separate Maven repository. Verify the JAR and POM, then run a fresh sample offline as shown above. The example reactor command selects `AntCliTest`.
3. See the [1.0.0 changelog](../CHANGELOG.md) for the verification scope. Signing and publishing require separate approval.
