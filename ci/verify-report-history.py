"""Check the extracted ZIP against the CI collection contract."""

from datetime import datetime, timedelta
import json
import os
from pathlib import Path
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
    key = tuple(source["key"].values())
    require(key not in keys and source["branch"] == snapshot["branch"]
            and as_of - timedelta(days=30) <= instant(source["startedAt"]) <= as_of,
            "Duplicate run attempt or run outside the 30-day window")
    keys.add(key)
    for entry in row["cases"]:
        if entry["report"]:
            page, anchor = entry["report"].split("#")
            require(f"id='{anchor}'" in (folder / page).read_text(encoding="utf-8"),
                    "History case link points to a missing case")
preview = os.environ.get("PREVIEW_SHA")
if preview:
    expected = {"Ant verification": 2, "Ant Quickstart": 1}
    for workflow, expected_shards in expected.items():
        require(any(row["source"]["key"]["workflow"] == workflow and row["source"]["commit"] == preview
                    and sum(bool(shard["report"]) for shard in row["shards"]) == expected_shards
                    and row["cases"] for row in rows), f"Missing current hosted CI reports from {workflow}")
print(f"Verified {len(rows)} workflow run attempts and all packaged case links.")
