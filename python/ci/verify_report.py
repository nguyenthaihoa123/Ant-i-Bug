"""Run the Ant CLI and verify portable reports in an offline Chromium context."""

import argparse
import json
import shutil
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from playwright.sync_api import sync_playwright


def run_and_verify(root, name, targets, options, counts, exit_code, images):
    output = root / name
    process = subprocess.run(
        [sys.executable, "-m", "antibug.cli", "run", "--json", "--output", str(output),
         "--", "-q", *targets, *options],
        check=False, stdout=subprocess.PIPE, text=True, encoding="utf-8",
    )
    assert process.returncode == exit_code, (process.returncode, process.stdout)
    result = json.loads(process.stdout)
    archive_path = output / "ant-report.zip"
    with ZipFile(archive_path) as archive, TemporaryDirectory() as temp:
        assert archive.testzip() is None
        assert json.loads(archive.read("result.json")) == result
        cases = result["manifest"]["cases"]
        assert result["run"]["exitCode"] == exit_code
        assert result["run"]["report"] == "index.html"
        assert (result["dashboard"]["passed"], result["dashboard"]["failed"],
                result["dashboard"]["skipped"]) == counts
        assert result["dashboard"]["total"] == len(cases)
        assert result["dashboard"]["durationMs"] == sum(case["durationMs"] for case in cases)
        (output / "cli-result.json").write_text(process.stdout, encoding="utf-8")
        archive.extractall(temp)
        with sync_playwright() as playwright:
            browser = playwright.chromium.launch()
            try:
                page = browser.new_page(offline=True)
                external = []
                page.on("request", lambda req: external.append(req.url) if req.url.startswith("http") else None)
                page.goto((Path(temp) / "index.html").as_uri())
                assert page.title() == "Ant Test Report"
                assert page.locator(".totals b").all_text_contents() == [
                    str(sum(counts)), *map(str, counts),
                ]
                for case in cases:
                    row = page.locator(f'#{case["anchor"]}')
                    assert row.count() == 1
                    assert row.locator("strong").inner_text() == case["status"]
                    for image in row.locator("img").all():
                        row.evaluate("node => node.open = true")
                        image.scroll_into_view_if_needed()
                        image.evaluate("node => node.decode()")
                assert page.locator("img").count() == images
                if name == "negative":
                    assert page.locator("details:has(.FAIL) img").count() == 3
                assert not external, external
            finally:
                browser.close()
    shutil.copyfile(archive_path, root / f"{name}-ant-report.zip")
    print(f"{name}: JSON matches ZIP. Opened offline with {len(cases)} cases and {images} screenshots.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, default=Path("artifacts"))
    parser.add_argument("--workers", type=int, default=0, help="Run the report fixture through pytest-xdist")
    args = parser.parse_args()
    parallel = ["-n", str(args.workers)] if args.workers else []
    run_and_verify(args.output, "quickstart", ["examples/orders/test_orders.py"], parallel,
                   (2, 0, 0), 0, 0)
    demo = ["examples/orders/test_orders.py", "examples/orders/report_demo.py"]
    run_and_verify(args.output, "negative", demo, [*parallel, "--ant-capture-step"], (2, 1, 1), 1, 5)
    run_and_verify(args.output, "capture-off", demo, [*parallel, "--ant-no-capture-failure"], (2, 1, 1), 1, 0)


if __name__ == "__main__":
    main()
