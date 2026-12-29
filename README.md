# Ant Framework

<img src="branding/ant-locator/ant-framework-logo.png" alt="Ant Framework in hand lettering beside a doodled ant between curly braces on a cream banner" width="720">

Ant Framework is a Java 21 toolkit for automated web, REST API, database, and mobile testing. Build Ant from source and run the Quickstart against a local Web and REST API fixture.

For pytest-based Web and REST API automation, use [Ant for Python](python/README.md).

## Components

| Component | Purpose |
| --- | --- |
| [Ant Web](ant-web/README.md) | Run Chromium, Firefox, and WebKit through Playwright. `AntWebTest` manages the browser context. Page Objects use a default constructor, and Ant injects elements and components through `@WebElement` and `@InjectComponent`. Locator alternatives share a single timeout and are tried in order. |
| Core, Data, and [Wait](ant-wait/README.md) | Manage configuration, test lifecycle, logging, JSON data through `@AntData`, wait conditions, and assertions. The runner supports parallel execution, sharding, rerunning failures, and HTML reports. |
| [Ant API](ant-api/README.md) | Send REST requests, manage authentication, validate JSONPath results and JSON Schema, and pass data between test steps. |
| [Ant Database](ant-database/README.md) | Query databases, verify data, and manage transactions through JDBC. |
| [Ant Mobile](ant-mobile/README.md) | Manage Appium sessions and declare native locators with `@Native`. |
| [Ant CLI](ant-cli/README.md) | Create Maven projects, generate pages, components, and tests, and select tests by suite or tag. |
| [IntelliJ plugin](ant-intellij/README.md) | Generate code and record interactions on a local HTML fixture. Preview, insert, and replay the recorded steps. |

## Run your first test

Install JDK 21 and Maven 3.9.9. From the source checkout, enter `quickstart/ai` and run `./setup.ps1` in PowerShell or `sh setup.sh` on Linux.

```sh
java -jar .ant/ant-cli.jar test . --json
```

The test checks that a known order returns HTTP 200 and displays `READY` in Chromium. Extract `ant-report.zip` from the run directory and open `index.html` to see the dashboard. You can also download `ant-report.zip` directly from a Quickstart run under **Actions → Artifacts**. The [Quickstart guide](quickstart/ai/README.md) explains how to find the ZIP and add another scenario.

## Read reports offline

| Report | How to open it |
| --- | --- |
| One test run | Extract `ant-report.zip` and open `index.html`. |
| Reports collected locally | Use [`ant-cli report merge`](ant-cli/README.md#combine-portable-reports) to combine runs or shards, then extract the output ZIP. |
| 30-day CI history | Open [Ant Global Report history](https://github.com/nguyenthaihoa123/Ant-i-Bug/actions/workflows/ant-report-history.yml) in GitHub Actions. Download `ant-global-report-history.zip` from the latest successful run on `main`, extract it, and open `index.html`. |

The CI history combines Ant verification and Quickstart. Filter by workflow, date, environment, platform, or test name, and open any shard whose evidence is still available. See the [CI history guide](ant-cli/README.md#track-ci-report-history) for statuses and retention.

## Brand assets

[Horizontal logo](branding/ant-locator/ant-framework-logo.png) · [GitHub icon](branding/ant-locator/ant-framework-github-icon.png) · [IntelliJ icon](branding/ant-locator/ant-framework-intellij-icon.png)

## Ant Quickstart for AI

The AI starter includes a loopback Web and API fixture, Windows and Linux setup, the `ant-testing` skill, and a GitHub Actions workflow for your starter repository.

Give your coding agent this repository’s clone URL and the behavior you want to test. With terminal access and read access to the repository, it can follow [AGENTS.md](AGENTS.md) and build, write, and run tests from source. See [Start from a Git link](quickstart/ai/README.md#start-from-a-git-link) for an example. The [Quickstart ZIP](quickstart/ai/README.md#download-the-quickstart-zip) can also be downloaded from a successful CI run.
