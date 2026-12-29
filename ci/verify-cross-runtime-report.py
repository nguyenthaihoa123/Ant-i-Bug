"""Stage trusted same-run inputs, then verify the portable combined dashboard."""

import argparse
import json
import os
import shutil
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile

INPUTS = {
    "java-linux": ("ant-java-cross-runtime/ant-report.zip", (2, 0, 0)),
    "python-linux": ("ant-python-reports-Linux/negative-ant-report.zip", (2, 1, 1)),
    "python-windows": ("ant-python-reports-Windows/quickstart-ant-report.zip", (2, 0, 0)),
}
JAR = "ant-cli/target/ant-cli-1.0.0.jar"


def manifest(path):
    with ZipFile(path) as archive:
        return json.loads(archive.read("result.json"))["manifest"]


def merge(folder, output):
    subprocess.run(
        ["java", "-jar", JAR, "report", "merge", str(folder), f"--out={output}",
         f"--expect-scopes={','.join(INPUTS)}"], check=True,
    )


def prepare(inputs, output):
    output.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory() as directory:
        staged = Path(directory)
        metadata = {}
        key = None
        for scope, (artifact, _) in INPUTS.items():
            archive = inputs / artifact
            if not archive.is_file():
                continue
            data = manifest(archive)
            assert data["scope"] == scope
            identity = tuple(data[field] for field in ("project", "branch", "commit", "group"))
            key = identity if key is None else key
            assert identity == key, f"Unrelated report input for {scope}"
            if os.getenv("GITHUB_ACTIONS") == "true":
                expected = (
                    os.environ["GITHUB_REPOSITORY"], os.environ["GITHUB_REF_NAME"], os.environ["GITHUB_SHA"],
                    f'{os.environ["GITHUB_RUN_ID"]}.{os.environ["GITHUB_RUN_ATTEMPT"]}',
                )
                assert identity == expected
            metadata[scope] = data
            shutil.copyfile(archive, staged / f"{scope}.zip")
        merge(staged, output / "ant-global-report.zip")
        if set(metadata) != set(INPUTS):
            print(f"Missing report inputs: {', '.join(sorted(set(INPUTS) - set(metadata)))}")
            return

        # Exercise the merge contract with equal case identity in two runtime scopes.
        python_zip = staged / "python-linux.zip"
        java_case = metadata["java-linux"]["cases"][0]
        collision = staged / "collision.zip"
        with ZipFile(python_zip) as original, ZipFile(collision, "w", ZIP_DEFLATED) as modified:
            for member in original.namelist():
                payload = original.read(member)
                if member == "result.json":
                    result = json.loads(payload)
                    result["manifest"]["cases"][0].update(
                        {field: java_case[field] for field in ("id", "name", "platform", "environment")}
                    )
                    payload = json.dumps(result).encode()
                modified.writestr(member, payload)
        collision.replace(python_zip)
        shutil.copyfile(python_zip, staged / "duplicate.zip")
        merge(staged, output / "duplicate-demo.zip")
        (staged / "duplicate.zip").unlink()
        (staged / "python-windows.zip").unlink()
        merge(staged, output / "missing-demo.zip")


def check_page(browser, path, expected_scopes, duplicates, inspect_failure=False):
    with ZipFile(path) as archive, TemporaryDirectory() as directory:
        assert archive.testzip() is None
        data = json.loads(archive.read("global-result.json"))
        assert data["schemaVersion"] == 1
        assert data["uniqueArchives"] == len(expected_scopes) and data["duplicateArchives"] == duplicates
        assert data["inputArchives"] == len(expected_scopes) + duplicates
        missing = sorted(set(INPUTS) - expected_scopes)
        assert data["scopeCoverage"] == {
            "expected": sorted(INPUTS), "received": sorted(expected_scopes), "missing": missing,
            "status": "INCOMPLETE" if missing else "COMPLETE",
        }
        runs = {run["cohort"]["scope"]: run for run in data["runs"]}
        assert len(data["runs"]) == len(runs) and set(runs) == expected_scopes
        for scope, run in runs.items():
            counts = tuple(run["totals"][state] for state in ("passed", "failed", "skipped"))
            assert counts == INPUTS[scope][1]
            assert all(case["report"].split("#", 1)[0] in archive.namelist() for case in run["cases"])
        if duplicates:
            def case_keys(scope):
                return {tuple(case["result"][field] for field in ("id", "platform", "environment"))
                        for case in runs[scope]["cases"]}
            assert case_keys("java-linux") & case_keys("python-linux")

        archive.extractall(directory)
        root = Path(directory)
        page = browser.new_page(offline=True)
        try:
            requests = []
            page.on("request", lambda request: requests.append(request.url) if request.url.startswith("http") else None)
            page.goto((root / "index.html").as_uri())
            coverage = page.locator("#scope-coverage").inner_text()
            assert ("incomplete" in coverage) == bool(missing)
            assert all(scope in coverage for scope in missing)
            assert page.locator("#runs tr").count() == len(expected_scopes)
            for runtime in ("java", "python"):
                scopes = {scope for scope in expected_scopes if scope.startswith(f"{runtime}-")}
                if scopes:
                    page.select_option("#runtime", value=runtime)
                    rows = page.locator("#runs tr").all_text_contents()
                    assert len(rows) == len(scopes)
                    assert all(any(scope in row for row in rows) for scope in scopes)
            page.select_option("#runtime", value="")
            for scope in expected_scopes:
                options = page.locator("#cohort option").all()
                key = next(option.get_attribute("value") for option in options if scope in option.inner_text())
                page.select_option("#cohort", value=key)
                row = page.locator("#runs tr")
                assert row.count() == 1 and scope in row.inner_text()
                assert row.locator("td").nth(2).inner_text() == " / ".join(map(str, INPUTS[scope][1]))
            if inspect_failure:
                run = runs["python-linux"]
                link = run["shards"][0]["report"]
                page.select_option("#cohort", value="")
                assert page.locator(f'#runs a[href="{link}"]').count() == 1
                page.goto((root / link).as_uri())
                images = page.locator("details:has(.FAIL) img")
                assert images.count() == 3
                for image in images.all():
                    image.scroll_into_view_if_needed()
                    image.evaluate("node => node.decode()")
            assert not requests, requests
        finally:
            page.close()
    print(f"{path.name}: {len(expected_scopes)} scopes, {duplicates} duplicates, {len(missing)} missing. Verified offline.")


def verify(output, downloaded):
    from playwright.sync_api import sync_playwright

    published = next(iter(downloaded.rglob("ant-global-report.zip")))
    assert published.read_bytes() == (output / "ant-global-report.zip").read_bytes()
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        try:
            check_page(browser, published, set(INPUTS), 0, inspect_failure=True)
            check_page(browser, output / "duplicate-demo.zip", set(INPUTS), 1)
            check_page(browser, output / "missing-demo.zip", set(INPUTS) - {"python-windows"}, 0)
        finally:
            browser.close()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("prepare", "verify"))
    parser.add_argument("input", type=Path, help="Downloaded job artifacts or the downloaded global ZIP")
    parser.add_argument("output", type=Path, help="Directory for combined and verification ZIPs")
    args = parser.parse_args()
    if args.mode == "prepare":
        prepare(args.input, args.output)
    else:
        verify(args.output, args.input)


if __name__ == "__main__":
    main()
