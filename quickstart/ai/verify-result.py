"""Verify a Quickstart result from the project or its downloadable report ZIP."""

import argparse
import json
import os
import re
from html import unescape
from pathlib import Path
from urllib.parse import unquote
from zipfile import ZipFile


def read_archive(path):
    with ZipFile(path) as archive:
        names = set(archive.namelist())
        if not {"index.html", "result.json"} <= names or archive.testzip() is not None:
            raise SystemExit("Expected an intact report ZIP with index.html and result.json at its root")
        result = json.loads(archive.read("result.json"))
        if result["run"]["report"] != "index.html":
            raise SystemExit("The archived JSON must point directly to index.html")
        dashboard = archive.read("index.html").decode("utf-8")
        fragments = set(re.findall(r"\bid=['\"]([^'\"]+)['\"]", dashboard))
        for link in re.findall(r"\b(?:href|src)=['\"]([^'\"]+)['\"]", dashboard):
            target = unquote(unescape(link))
            if target == "index.html" or target.startswith("#") and target[1:] in fragments:
                continue
            if not target.startswith("assets/") or target not in names:
                raise SystemExit(f"Dashboard link is missing from the ZIP: {target}")
        counts = dict(re.findall(r"data-count=['\"]([^'\"]+)['\"]>(\d+)<", dashboard))
        for key in ("total", "passed", "failed", "skipped", "recovered"):
            if counts.get(key) != str(result["dashboard"][key]):
                raise SystemExit(f"Dashboard count differs from the JSON: {key}")
        return result, dashboard


def read_project():
    result = json.loads(Path("quickstart-result.json").read_text(encoding="utf-8"))
    if result["mavenExitCode"] != 0 or not result["run"] or not result["run"]["report"]:
        raise SystemExit("Expected a successful Maven run with an HTML dashboard")
    root = Path("target/ant-runs").resolve()
    report = Path(result["run"]["report"]).resolve()
    if not report.is_relative_to(root) or report.name != "index.html" or not report.is_file():
        raise SystemExit("Ant dashboard is missing or outside the run directory")
    return result, report.read_text(encoding="utf-8")


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--archive", type=Path, help="Check the downloaded ant-report.zip")
args = parser.parse_args()
result, dashboard = read_archive(args.archive) if args.archive else read_project()
run = result["run"]
if (result["schemaVersion"] != 1 or run["passed"] < 1 or run["passed"] != run["started"]
        or any(run[key] for key in ("failures", "skipped", "aborted"))):
    raise SystemExit("Expected passing Ant cases")

baseline = "demo.OrderLookupTest#showsReadyForKnownOrder/1/CHROMIUM"
if not any(case["id"] == baseline and case["status"] == "SUCCESSFUL" for case in run["cases"]):
    raise SystemExit("The known-order Web and API case did not pass")

statuses = re.findall(r"<details\b[^>]*\bdata-status=['\"]([^'\"]+)['\"]", dashboard)
if statuses != ["PASS"] * run["passed"] or "OrderLookupTest-showsReadyForKnownOrder-" not in dashboard:
    raise SystemExit("The dashboard does not match the passing JSON result")

summary = f'Ant Quickstart passed {run["passed"]}/{run["started"]}.\nDashboard: `{run["report"]}`\n'
print(summary, end="")
if path := os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(path, "a", encoding="utf-8") as output:
        output.write(summary)
