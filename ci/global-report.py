"""Build and check a global report using only the local Quickstart fixture."""

import argparse
import json
import os
import shutil
import subprocess
from pathlib import Path
from zipfile import ZipFile


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def create(project, output):
    inputs = output / "inputs"
    inputs.mkdir(parents=True, exist_ok=False)
    cli = ["java", "-jar", str(project / ".ant/ant-cli.jar")]
    source = project / "src/test/java/demo/OrderLookupTest.java"
    original = source.read_bytes()
    assertion = b'orders.verifyStatus("READY")'
    require(original.count(assertion) == 1, "The Quickstart assertion has changed")
    env = {
        **os.environ,
        "ANT_REPORT_PROJECT": "Orders Quickstart",
        "ANT_REPORT_BRANCH": os.environ.get("GITHUB_REF_NAME", "main"),
        "ANT_REPORT_SCOPE": "Web + API",
        "ANT_CAPTURE_ON_FAILURE": "true",
        "ANT_TRACE_ON_FAILURE": "false",
        "ANT_VIDEO": "false",
    }
    try:
        for number, shard in enumerate(("2/2", "1/1", "1/1"), 1):
            group = f"orders-run-{number}"
            expected_failed = int(number == 2)
            source.write_bytes(original.replace(assertion, b'orders.verifyStatus("CANCELLED")')
                               if expected_failed else original)
            process = subprocess.run(
                [*cli, "test", str(project), "--suite=demo.OrderLookupTest", f"--shard={shard}", "--json"],
                env={**env, "ANT_REPORT_GROUP": group}, stdout=subprocess.PIPE, check=False,
            )
            (output / f"{group}.json").write_bytes(process.stdout)
            result = json.loads(process.stdout)
            run = result["run"]
            require((process.returncode, result["mavenExitCode"]) == (expected_failed, expected_failed)
                    and run and run["started"] == 1 and run["failures"] == expected_failed
                    and run["passed"] == 1 - expected_failed and run["report"],
                    f"Unexpected result in {group}")
            archive = (project / run["report"]).parent.parent / "ant-report.zip"
            shutil.copyfile(archive, inputs / f"{group}.zip")
    finally:
        source.write_bytes(original)
    shutil.copyfile(inputs / "orders-run-1.zip", inputs / "orders-run-1-copy.zip")
    subprocess.run([*cli, "report", "merge", str(inputs), f"--out={output / 'ant-global-report.zip'}"], check=True)


def extract(archive, output):
    with ZipFile(archive) as report:
        require(report.testzip() is None and "index.html" in report.namelist(), "Invalid portable ZIP")
        data = json.loads(report.read("global-result.json"))
        require((data["schemaVersion"], data["inputArchives"], data["uniqueArchives"], data["duplicateArchives"])
                == (1, 4, 3, 1), "Unexpected ZIP totals")
        runs = data["runs"]
        require([(run["group"], run["status"]) for run in runs] == [
            ("orders-run-1", "INCOMPLETE"), ("orders-run-2", "FAIL"), ("orders-run-3", "PASS"),
        ] and runs[0]["missingShards"] == [{"first": 1, "last": 1}], "Unexpected shard coverage or status")
        commit = os.environ.get("GITHUB_SHA")
        require(not commit or all(run["commit"] == commit for run in runs), "Report is from the wrong commit")
        changes = data["changes"]
        require([(row["status"], row["group"]) for row in changes] == [
            ("NEW", "orders-run-2"), ("FIXED", "orders-run-3"),
        ], "Unexpected failure history")
        page, anchor = changes[0]["test"]["report"].split("#")
        require(f"id='{anchor}'".encode() in report.read(page), "Failure case link points to a missing case")
        assets = str(Path(page).parent.as_posix()) + "/assets/"
        captures = [name for name in report.namelist() if name.startswith(assets) and name.endswith("-screenshot.png")]
        require(captures and all(report.read(path).startswith(b"\x89PNG\r\n\x1a\n") for path in captures),
                "The failure screenshot is missing")
        output.mkdir(parents=True, exist_ok=False)
        report.extractall(output)
    print("Downloaded ZIP has three runs, one duplicate, missing shard 1, and the failure screenshot.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("create", "extract"))
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    operation = create if args.action == "create" else extract
    operation(args.source.resolve(), args.output.resolve())
