import argparse
import json
import subprocess
import sys
from pathlib import Path
from zipfile import BadZipFile, ZipFile


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(prog="ant")
    subcommands = parser.add_subparsers(required=True)
    run = subcommands.add_parser("run", help="Run pytest and export an offline Ant report")
    run.add_argument("--json", action="store_true", help="Print one JSON result to stdout")
    run.add_argument("--output", type=Path, default=Path("artifacts"))
    run.add_argument("pytest_args", nargs=argparse.REMAINDER, help="Pass pytest arguments after --")
    args = parser.parse_args(argv)
    forwarded = args.pytest_args
    if forwarded[:1] == ["--"]:
        forwarded = forwarded[1:]
    if any(arg == "--ant-output" or arg.startswith("--ant-output=") for arg in forwarded):
        parser.error("Use ant run --output to select the report directory")
    archive = args.output / "ant-report.zip"
    previous = archive.stat() if archive.exists() else None
    command = [sys.executable, "-m", "pytest", f"--ant-output={args.output}", *forwarded]
    process = subprocess.run(command, stdout=sys.stderr if args.json else None, check=False)
    try:
        current = archive.stat()
        if previous and (current.st_ino, current.st_mtime_ns) == (previous.st_ino, previous.st_mtime_ns):
            raise ValueError("No new report")
        with ZipFile(archive) as report:
            result = json.loads(report.read("result.json"))
    except (OSError, ValueError, KeyError, BadZipFile):
        if args.json:
            print(json.dumps({"schemaVersion": 1, "error": "No new Ant report", "exitCode": process.returncode or 2}))
        else:
            print("No new Ant report", file=sys.stderr)
        return process.returncode or 2
    if args.json:
        print(json.dumps(result, ensure_ascii=True))
    else:
        print(f"Ant report: {archive}")
    return process.returncode


if __name__ == "__main__":
    raise SystemExit(main())
