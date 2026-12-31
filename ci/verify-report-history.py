"""Check the extracted ZIP against the CI collection contract."""

from datetime import datetime, timedelta
import json
import os
from pathlib import Path
import re
import sys


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def instant(value):
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


folder = Path(sys.argv[1])
snapshot = json.loads((folder / "history.json").read_text(encoding="utf-8"))
history = json.loads((folder / "global-result.json").read_text(encoding="utf-8"))["history"]
rows = history["runs"]
require(snapshot["schemaVersion"] == 1 and history["windowDays"] == 30
        and snapshot["asOf"] == history["asOf"] and len(snapshot["runs"]) == len(rows),
        "History snapshot and dashboard disagree")
as_of = instant(history["asOf"])
keys = set()
for row in rows:
    source = row["source"]
    key = tuple(source["key"].get(field) for field in ("workflow", "runId", "attempt", "scope"))
    require(key not in keys and source["branch"] == snapshot["branch"]
            and as_of - timedelta(days=30) <= instant(source["startedAt"]) <= as_of,
            "Duplicate run attempt or run outside the 30-day window")
    keys.add(key)
    for entry in row["cases"]:
        if entry["report"]:
            page, anchor = entry["report"].split("#")
            pattern = rf"""\bid=(["']){re.escape(anchor)}\1"""
            require(re.search(pattern, (folder / page).read_text(encoding="utf-8")),
                    "History case link points to a missing case")
preview = os.environ.get("PREVIEW_SHA")
cross_runtime = os.environ.get("PREVIEW_SOURCE") == "cross-runtime"
if preview and cross_runtime:
    expected = {"java-linux", "python-linux", "python-windows"}
    featured = [row for row in rows if row["source"]["commit"] == preview
                and row["source"]["key"]["runId"] == int(os.environ["GITHUB_RUN_ID"])
                and row["source"]["key"]["attempt"] == int(os.environ["GITHUB_RUN_ATTEMPT"])]
    require({row["source"]["key"].get("scope") for row in featured
             if row["cases"] and any(shard["report"] for shard in row["shards"])} == expected,
            "Missing current Java or Python CI report")
    require(all(row["status"] == "PASS" for row in featured), "Expected passing canonical reports")
elif preview:
    expected = {"Ant verification": 2, "Ant Quickstart": 1}
    for workflow, expected_shards in expected.items():
        require(any(row["source"]["key"]["workflow"] == workflow and row["source"]["commit"] == preview
                    and sum(bool(shard["report"]) for shard in row["shards"]) == expected_shards
                    and row["cases"] for row in rows), f"Missing current hosted CI reports from {workflow}")
print(f"Verified {len(rows)} workflow scope attempts and all packaged case links in the 30-day window.")

if "--browser" in sys.argv[2:]:
    from playwright.sync_api import sync_playwright

    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        try:
            page = browser.new_page(offline=True)
            external = []
            errors = []
            page.on("request", lambda request: external.append(request.url) if request.url.startswith("http") else None)
            page.on("pageerror", lambda error: errors.append(str(error)))
            page.goto((folder.resolve() / "index.html").as_uri())
            require(page.locator("#show-history").get_attribute("aria-pressed") == "true", "History did not open")
            require("30-day" in page.locator("#history-window").inner_text(), "Wrong history window")
            baseline = page.locator("#history-runs tr").count()
            if rows:
                require(baseline == len(rows), "Rendered history row count differs from JSON")
            if cross_runtime:
                page.select_option("#history-workflow", "Ant Python verification")
                page.select_option("#history-runtime", "Python")
                page.select_option("#history-os", "Windows")
                displayed = page.locator("#history-runs tr").all_text_contents()
                require(displayed and all("Python Windows" in row for row in displayed),
                        "Runtime and operating system filters failed")
                page.locator("#history-case").fill("test_order")
                cases = page.locator("#history-runs details a").all()
                require(bool(cases), "Case filter lost the Windows Orders test")
                target = cases[0].get_attribute("href")
                report, anchor = target.split("#", 1)
                page.goto((folder.resolve() / report).as_uri() + "#" + anchor)
                require(page.locator(f"[id='{anchor}']").count() == 1, "Offline case link did not resolve")
            require(not external and not errors, "Dashboard made an external request or raised a script error")
        finally:
            browser.close()
    print("Opened the downloaded history index.html offline in Chromium.")
