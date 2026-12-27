#!/bin/sh
set -eu
cd "$(dirname "$0")/.."

mkdir -p target
bundle="$(mktemp -d target/ant-agent-demo-XXXXXXXX)"
printf 'Ant demo bundle: %s\n' "$bundle"

# The bundled orders fixture uses synthetic data and binds to loopback.
export ANT_CAPTURE_ON_STEP=false ANT_CAPTURE_ON_SUCCESS=false ANT_CAPTURE_ON_FAILURE=false
export ANT_TRACE_ON_FAILURE=false ANT_VIDEO=false
export ANT_HEADLESS=true

status=0
java -jar ant-cli/target/ant-cli-1.0.0.jar test ant-web \
  --suite=OrderFlowTest,OrderApiOnlyTest --browsers=chromium --json > "$bundle/result.json" || status=$?

"${PYTHON:-python3}" - "$bundle" "$status" <<'PY'
import json
import shutil
import sys
from pathlib import Path, PurePosixPath

bundle = Path(sys.argv[1])
exit_code = int(sys.argv[2])
result = json.loads((bundle / "result.json").read_text(encoding="utf-8"))
run = result["run"]
if run and run["report"]:
    relative = PurePosixPath(run["report"])
    if (relative.is_absolute() or ".." in relative.parts
            or relative.parts[:2] != ("target", "ant-runs") or relative.name != "index.html"):
        raise SystemExit("Unexpected Ant report path")
    report = Path("ant-web", *relative.parts)
    if not report.is_file():
        raise SystemExit("Ant dashboard is missing")
    archive = report.parent.parent / "ant-report.zip"
    if not archive.is_file():
        raise SystemExit("Ant report ZIP is missing")
    shutil.copyfile(archive, bundle / archive.name)
    print(f"Ant report: {bundle / archive.name} (extract and open index.html)")

if result["schemaVersion"] != 1 or exit_code != 0 or result["mavenExitCode"] != 0 or not run or not run["report"]:
    raise SystemExit("Ant demo failed or produced no dashboard")

expected = {
    "ant.example.orders.OrderFlowTest#confirmOrderAcrossWebAndApi",
    "ant.example.orders.OrderApiOnlyTest#createAndReadWithoutBrowser",
}
successful = {case["id"].split("/", 1)[0] for case in run["cases"] if case["status"] == "SUCCESSFUL"}
if successful != expected or (run["started"], run["passed"]) != (2, 2) or any(
    run[field] for field in ("aborted", "skipped", "failures")
):
    raise SystemExit("Expected both orders demo cases to pass")
print("Verified 2/2 orders cases and the Ant dashboard")
PY
