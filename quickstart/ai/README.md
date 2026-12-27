# Ant Quickstart for AI

Run a local Web and REST API test, then use the included `ant-testing` skill to add another scenario. The sample starts its own loopback server and uses synthetic orders.

## Start from a Git link

Give a coding agent with terminal access the repository URL and a test requirement:

> `<Git clone URL>` — Add an unknown-order test. Verify HTTP 404 with code `ORDER_NOT_FOUND` and confirm the browser displays `Order not found`. Run the tests and share the report.

The agent can clone the repository with Git, read the root `AGENTS.md` and the starter instructions, and run setup inside `quickstart/ai`. It should run the existing case first, add the requested test, and rerun the suite. The result should include the exit code, case counts, and HTML dashboard path. Setup builds Ant from the checkout and uses a project-local Maven repository.

The agent needs Git, JDK 21, Maven 3.9.9, and access to Maven dependencies and Chromium. For a private repository, configure GitHub read access in the agent's environment before starting.

## Download the Quickstart ZIP

1. On GitHub, open **Actions → Ant Quickstart from source** in this repository.
2. Open a successful run on `main` and click **Ant-Quickstart-for-AI.zip** under **Artifacts**. The run summary links to the same file and lists its SHA-256 digest.
3. Extract the ZIP once and open the `ant-ai-quickstart` directory.

The workflow requests 30-day retention for the ZIP. If no recent download is available, a repository maintainer can use **Run workflow** on `main` to create a new ZIP.

## Set up the starter

Use JDK 21 and Maven 3.9.9 on PATH. Check both with `java -version` and `mvn -version`. Run setup from the extracted `ant-ai-quickstart` directory. If you cloned the repository, run it from `quickstart/ai` in the source checkout.

**Windows PowerShell**

```powershell
.\setup.ps1
```

**Linux**

```sh
sh setup.sh
```

On Ubuntu CI or a disposable Linux host where you have permission to install Playwright's OS dependencies, run `ANT_CHROMIUM_WITH_DEPS=1 sh setup.sh`. If the matching Chromium build is already available, set `ANT_SKIP_CHROMIUM_INSTALL=1` to reuse it.

Setup uses a project-local Maven repository under `.ant/repository` and stages the matching CLI at `.ant/ant-cli.jar`. Source mode builds Ant from its parent checkout. The ZIP includes the matching Ant modules and CLI. Maven needs access to its configured dependency repositories on the first run, and Playwright may need network access to install Chromium.

## Run your first test

```sh
java -jar .ant/ant-cli.jar test . --json
```

The known-order case checks HTTP 200, then looks up the same order in Chromium and verifies that the page shows `READY`. Expect `started=1`, `passed=1`, and `failures=0` in the JSON counts. Ant prints the path to `ant-report.zip` on stderr. Extract it and open `index.html` at the root in a browser. The ZIP includes `result.json` and any captures linked from the dashboard. The dashboard works offline.

For automation, `run.report` in the CLI output still points to the project's HTML report. To save the CLI JSON separately, redirect stdout to a file and keep stderr visible for diagnostics.

Start at **Failures to Investigate** to jump to a failing case. Select a group in **Case Outcomes** to filter the case list, or open a case from **Slowest Cases**. Case durations include all attempts. **Failures by Type** appears when the run has more than one final failure type. Expand an attempt to see its timeline and captures.

In the ZIP's `result.json`, `dashboard` counts each case once, including cases that passed after retry. `run` contains the JUnit execution counts, which can include aborted attempts.

## Add a case with an AI agent

Open this folder in the agent. Give it this prompt:

> Use `$ant-testing` and the local orders contract to add an unknown-order test. Verify HTTP 404 with code `ORDER_NOT_FOUND`, then check that looking up the same ID in the browser displays `Order not found`. Reuse the existing fixture and Page Object, run the suite, and give me the Ant dashboard path.

The [orders contract](REQUIREMENT.md) defines both scenarios. Inspect the result and the generated assertions before sharing the test.

## Run in GitHub Actions

The repository workflow builds the CLI and Ant modules from the same source commit. It runs the starter from source, then checks the starter ZIP by downloading and running it on Windows and Linux. In **Artifacts**, `ant-report.zip` is the source-run report. The platform jobs publish `ant-report-Windows.zip` and `ant-report-Linux.zip`.

In the Ant-i-Bug source repository, [Ant Global Report history](https://github.com/nguyenthaihoa123/Ant-i-Bug/actions/workflows/ant-report-history.yml) also includes the Quickstart source run in the 30-day history. Download `ant-global-report-history.zip` from a successful run on `main`, extract it, and open `index.html` offline.

For a standalone starter repository, put the extracted files at the repo root, including `.github`, `.agents`, `.mvn`, and `.ant-bundle`. The workflow runs the local fixture on Chromium and uploads `ant-report.zip`. Extract the report ZIP once and open `index.html`.

This starter bundles a CLI and runner built together with JSON support. Its preview is distributed separately from the existing Ant Framework 1.0.0 release.
