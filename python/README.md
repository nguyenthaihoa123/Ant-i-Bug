# Ant(i)Bug for Python

Ant is a Python toolkit for Web and REST API tests with pytest, Playwright, and HTTPX. The Orders Quickstart starts a local HTTP server, looks up an order over REST, then verifies that the browser displays the same status.

## Run the Quickstart

Clone the repository and change to `python/`, or download and extract the `ant-python-quickstart.zip` artifact. Run the following commands from the directory containing `pyproject.toml`. Use Python 3.10 or later. The demo uses Chromium.

**Windows PowerShell**

```powershell
py -m venv .venv
.\.venv\Scripts\python.exe -m pip install .
.\.venv\Scripts\python.exe -m playwright install --only-shell chromium
.\.venv\Scripts\ant.exe run --output artifacts -- -q examples/orders/test_orders.py
```

**Linux**

```bash
python3 -m venv .venv
.venv/bin/python -m pip install .
.venv/bin/python -m playwright install --with-deps --only-shell chromium
.venv/bin/ant run --output artifacts -- -q examples/orders/test_orders.py
```

The demo should report two passing cases. Extract `artifacts/ant-report.zip` and open `index.html` in a browser. The archive contains the dashboard, `result.json`, and any screenshots. The dashboard works offline. On GitHub, a workflow run publishes the verified dashboard ZIPs and the `ant-python-quickstart` source ZIP under **Actions → Artifacts**.

## Write a test

Declare elements and components on subclasses of `AntPage` and `AntComponent`. The `ant_page` fixture creates a Page Object with the current test's browser context. The `ant_api` fixture supplies a scoped HTTPX client. Set the API base URL with `--ant-base-url` or override `ant_base_url` to use a local server as the demo does.

```python
from antibug import AntPage, LocatorSpec, element


class OrdersPage(AntPage):
    status = element(
        LocatorSpec("test_id", "order-status"),
        LocatorSpec("xpath", "//output[@id='status'] | //output[@name='status']"),
    )


def test_ready(ant_page, ant_api, ant_base_url):
    response = ant_api.get("/api/orders/DEMO-001")
    assert response.status_code == 200
    orders = ant_page(OrdersPage)
    orders.browser_page.goto(ant_base_url)
    assert orders.status.wait_for_text(response.json()["status"])
```

Ant tries alternatives in declaration order. Click selects an actionable element, including when an earlier matching button is hidden, disabled, or covered. The action shares one timeout across alternatives. Wrap an XPath union in parentheses when it should remain a single selector. The complete example uses a scoped component and a browser form. [Orders Quickstart](examples/orders/test_orders.py)

## CLI and reports

Use `ant run --json --output artifacts -- -q examples/orders/test_orders.py` to emit one JSON document to stdout. Pytest output goes to stderr. The command preserves the pytest exit code. Use a separate output directory for each run. Direct pytest invocation can also write a report with `--ant-output artifacts`.

| Pytest option | Behavior |
| --- | --- |
| `--ant-timeout 5` | Action timeout in seconds |
| `--ant-capture-step` | Screenshot after each successful element action or read |
| `--ant-capture-success` | Screenshot after a passing browser case |
| `--ant-no-capture-failure` | Disable browser failure screenshots |

Screenshots mask password inputs and elements marked `data-ant-mask`. Override `ant_screenshot_mask` for application-specific selectors, or disable capture on suites with sensitive screens. Keep credentials and private values out of pytest IDs and assertion messages. Use `--log-cli-level=INFO` to show Ant action names in the pytest log.

Run `python ci/verify_report.py` after installing the package and Chromium to check the CLI JSON and the extracted dashboard. The verifier runs an intentional failure and skip in a separate suite and checks the expected exit code.

## Run in parallel

Install the parallel extra with `python -m pip install '.[parallel]'`, then run:

```sh
ant run --json --output artifacts -- -n 2 --dist load -q examples/orders/test_orders.py
```

Each worker owns its browser. Each case gets a browser context and API client. Scope fixture data and mutable services to the worker or case. Use a separate report output directory for each invocation. The controller writes one ZIP and a single JSON result. A crashed worker makes the run fail and the report retains results and captures already received.

The Ant Python verification workflow checks isolated cases with one, two and four workers on Windows and Ubuntu. Its **ant-global-cross-runtime** artifact combines the Java Orders report and both Python reports. Extract the artifact and the inner `ant-global-report.zip`, then open `index.html`. Use **Runtime** for Java or Python and **Run scope** for a specific platform. **Input coverage** identifies missing report scopes.

For results across runs, open **Ant Global Report history** in GitHub Actions and download `ant-global-report-history.zip`. Extract it and open `index.html` offline. The History view retains 30 days of recorded results and shows whether a source report is missing or its evidence has expired. [CI report history](../ant-cli/README.md#track-ci-report-history)

## Use with a coding agent

Ask the agent to follow [ant-testing](.agents/skills/ant-testing/SKILL.md), give it the behavior you want to verify, and have it run the new test and inspect the report.
