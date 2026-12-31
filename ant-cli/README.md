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

The demo runs two cases against the local orders fixture. One creates an order through the API, confirms it in the browser, and verifies the database and API state. The other verifies the unauthenticated response and the API-only order flow. Each run retains its CLI JSON and prints the path to `target/ant-agent-demo-*/ant-report.zip`. Extract the ZIP and open `index.html`. The GitHub Actions workflow runs the same script and publishes `ant-report.zip` under **Artifacts**.

## Combine portable reports

Put the `ant-report.zip` files you want to compare in one folder. Give each file a distinct name and keep the output ZIP outside the input folder. Use a CLI built from this checkout.

```sh
java -jar ant-cli.jar report merge collected-reports --out=ant-global-report.zip
```

Extract the output ZIP and open `index.html` directly. The dashboard works offline and links to each shard's original report and captures. `global-result.json` contains the normalized runs, shard coverage, logical test cases and failure changes. Merge accepts portable Ant ZIPs from trusted test runs. Older reports without a manifest appear as **Legacy**, with unknown coverage and no case comparisons. The earliest ZIPs contain only JUnit totals, which the dashboard labels separately from logical case counts.

Use `--expect-scopes=java-linux,python-linux,python-windows` when collecting a known set of jobs. The dashboard and `global-result.json` identify any missing report scopes, including a job whose entire ZIP is missing.

For local runs, set `ANT_REPORT_PROJECT` and `ANT_REPORT_BRANCH` before running tests. Use the same `ANT_REPORT_GROUP` for every shard of a run, and a new value for the next run. Set `ANT_REPORT_COMMIT` to the revision being tested. On GitHub Actions these fields default to the repository, ref name, run ID plus attempt, and SHA. Local runs without a group use their unique runner ID. Use `ANT_REPORT_SCOPE` to distinguish jobs or modules collecting similar tests under the same run. On GitHub Actions the scope defaults to the job ID.

- Run grouping uses project, branch, scope, configured environment and browser matrix, selection filters and run group. Keep test layout and data row ordering stable when comparing runs. A byte-identical ZIP is counted once. Two different ZIPs for the same shard in one group cause the command to exit with an error.
- A run is **Incomplete** until all expected shard reports are present. The dashboard still shows outcomes observed in the received shards. Retries contribute attempts to one logical test case.
- **New failure** follows an observed pass. **Fixed** requires an observed pass after a failure. Prior observations must match the case, environment and platform in the same run scope. Missing and skipped cases cannot confirm a fix. Reports without a branch have no comparison baseline.
- The terminal JSON from `test --json` keeps its existing format. New portable single-run ZIPs add `manifest` with its own `schemaVersion`, run metadata and per-case results. Merge refuses to overwrite an existing output file.

## Track CI report history

1. Open [Ant Global Report history](https://github.com/nguyenthaihoa123/Ant-i-Bug/actions/workflows/ant-report-history.yml) in GitHub Actions.
2. Choose a successful run on `main` and download **ant-global-report-history.zip** from **Artifacts** or the run summary.
3. Extract the ZIP and open `index.html`. Keep the extracted folder together to follow shard and screenshot links offline.

**History** opens by default. Filter by workflow, runtime, operating system, date, environment, platform, or case. Expand a row to inspect cases and open available evidence. **Overview** summarizes the source ZIPs included in the download. The dashboard displays the CI conclusion separately from the test outcome.

| Status | Meaning |
| --- | --- |
| **Incomplete** | One or more expected shards have yet to supply a report. |
| **Report unavailable** | The collector has no valid source ZIP for this run. Older reports without a matching manifest also have this status. |
| **Evidence expired** | The snapshot still has the test outcomes, but the source ZIP for the shard is unavailable. |
| **Fixed** | The same case passed after an observed failure in a comparable run. |

The collector runs after Ant verification, Ant Quickstart or Ant Python verification completes on `main`, including failed runs whose jobs published a test report. Ant Python verification provides Java Orders, Python Windows and Python Linux reports from its regular test suites. Each run attempt records its own reports. A partial rerun shows missing reports for jobs it did not run. The daily run reconciles missed events. A maintainer can use **Run workflow** on `main` to refresh the report manually.

`history.json` holds the rolling 30-day snapshot. `global-result.json` holds the dashboard data. Source ZIPs are retained for seven days in Actions. The first collection can import available reports with matching manifests, and later snapshots carry their case outcomes forward for the rest of the 30-day window. Save the downloaded ZIP to retain a copy outside GitHub's artifact retention.

## Package and verify a release

1. Align the CLI and framework POM versions with the IntelliJ descriptor. The packaged CLI uses its POM version for the generated `ant:ant-framework-web` dependency. The generated project's own version is `1.0.0-SNAPSHOT`.
2. Run the release tests, package the artifacts, and install them into a separate Maven repository. Verify the JAR and POM, then run a fresh sample offline as shown above. The example reactor command selects `AntCliTest`.
3. See the [1.0.0 changelog](../CHANGELOG.md) for the verification scope. Signing and publishing require separate approval.
