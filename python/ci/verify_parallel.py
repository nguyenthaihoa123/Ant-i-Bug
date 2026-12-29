"""Verify worker overlap, per-case isolation and report recovery on worker loss."""

import json
import os
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def run_report(output, targets, options=(), env=None):
    process = subprocess.run(
        [sys.executable, "-m", "antibug.cli", "run", "--json", "--output", str(output),
         "--", "-q", *targets, *options],
        env=env, stdout=subprocess.PIPE, text=True, encoding="utf-8", check=False,
    )
    results = json.loads(process.stdout)
    with ZipFile(output / "ant-report.zip") as archive:
        assert json.loads(archive.read("result.json")) == results
    return process.returncode, results


def main():
    baseline = None
    with TemporaryDirectory(prefix="ant-parallel-") as temp:
        root = Path(temp)
        for n in (0, 1, 2, 4):
            barrier = root / f"barrier-{n}"
            barrier.mkdir()
            env = os.environ.copy()
            if n:
                env["ANT_PARALLEL_BARRIER"] = str(barrier)
            code, result = run_report(
                root / f"workers-{n}", ["examples/orders/parallel_demo.py"], ["-n", str(n)], env
            )
            assert code == 0 and result["run"]["exitCode"] == 0
            assert result["dashboard"]["passed"] == result["dashboard"]["total"] == 8
            cases = result["manifest"]["cases"]
            ids = {case["id"] for case in cases}
            if baseline is None:
                baseline = ids
            assert ids == baseline and len(cases) == len(ids) == 8
            workers = {case["worker"] for case in cases} - {""}
            assert workers == {marker.name for marker in barrier.iterdir()}
            assert len(workers) == n and not result["run"]["workerErrors"]
            print(f"workers={n}: 8 isolated cases; matching IDs and {n} concurrent worker participants.")

        code, result = run_report(root / "crash", ["examples/orders/worker_crash_demo.py"],
                                  ["-n", "1", "--max-worker-restart", "0"])
        assert code != 0 and result["run"]["exitCode"] == code
        assert result["run"]["workerErrors"] and result["run"]["failures"] > 0
        assert result["dashboard"]["passed"] == result["dashboard"]["failed"] == 1
        assert any(case["errorType"] == "WorkerCrash" for case in result["manifest"]["cases"])
        print("Worker crash: prior pass retained, crashed test recorded, nonzero exit code and valid ZIP.")


if __name__ == "__main__":
    main()
