"""Verify the Quickstart test result and its portable Ant dashboard."""

import json
import os
from pathlib import Path

result = json.loads(Path("quickstart-result.json").read_text(encoding="utf-8"))
run = result["run"]
if (result["schemaVersion"] != 1 or result["mavenExitCode"] != 0 or not run
        or run["passed"] < 1 or run["passed"] != run["started"]
        or any(run[key] for key in ("failures", "skipped", "aborted")) or not run["report"]):
    raise SystemExit("Expected passing Ant cases and an HTML dashboard")

baseline = "demo.OrderLookupTest#showsReadyForKnownOrder/1/CHROMIUM"
if not any(case["id"] == baseline and case["status"] == "SUCCESSFUL" for case in run["cases"]):
    raise SystemExit("The known-order Web and API case did not pass")

root = Path("target/ant-runs").resolve()
report = Path(run["report"]).resolve()
if not report.is_relative_to(root) or report.name != "index.html" or not report.is_file():
    raise SystemExit("Ant dashboard is missing or outside the run directory")

summary = f'Ant Quickstart passed {run["passed"]}/{run["started"]}.\nDashboard: `{run["report"]}`\n'
print(summary, end="")
if path := os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(path, "a", encoding="utf-8") as output:
        output.write(summary)
