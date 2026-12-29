import json
import os
from dataclasses import dataclass, field
from datetime import datetime, timezone
from html import escape
from pathlib import Path
from tempfile import NamedTemporaryFile
from uuid import uuid4
from zipfile import ZIP_DEFLATED, ZipFile


@dataclass
class Case:
    nodeid: str
    name: str
    platform: str = "PYTHON"
    worker: str = ""
    duration: float = 0
    status: str | None = None
    error_type: str = ""
    captures: list[tuple[str, bytes]] = field(default_factory=list)


def _setting(name, default):
    return os.getenv(name, "").strip() or default


class Report:
    def __init__(self, output: Path):
        self.output = output
        self.run_id = uuid4().hex
        self.started_at = datetime.now(timezone.utc).isoformat()
        self.cases: dict[str, Case] = {}
        self.collection_errors = 0
        self.failed_phases = 0
        self.worker_errors: set[str] = set()

    def write(self, exit_code: int) -> None:
        rows = []
        files = {}
        cases = []
        for case in sorted(self.cases.values(), key=lambda case: case.nodeid):
            if case.status is None:
                continue
            index = len(cases) + 1
            anchor = f"case-{index}"
            evidence = []
            for number, (label, screenshot) in enumerate(case.captures, start=1):
                location = f"assets/{index}-capture-{number}.png"
                files[location] = screenshot
                evidence.append(
                    f'<figure><a href="{location}"><img loading="lazy" src="{location}" '
                    f'alt="{escape(label)}"></a><figcaption>{escape(label)}</figcaption></figure>'
                )
            cases.append({
                "id": case.nodeid, "name": case.name, "suite": case.nodeid.split("::", 1)[0],
                "status": case.status, "platform": case.platform, "environment": "Default",
                "attempts": 1, "recovered": False, "durationMs": round(case.duration * 1000),
                "errorType": case.error_type, "anchor": anchor, "worker": case.worker,
            })
            rows.append(
                f'<details id="{anchor}" {"open" if case.status == "FAIL" else ""}>'
                f'<summary><strong class="{case.status}">{case.status}</strong> '
                f'{escape(case.name)} · {cases[-1]["durationMs"]} ms</summary>'
                f'<p>{escape(case.nodeid)} {escape(case.error_type)}</p>'
                + "".join(evidence) + "</details>"
            )
        counts = {
            "total": len(cases), "recovered": 0, "retries": 0,
            "durationMs": sum(case["durationMs"] for case in cases),
            **{key: sum(case["status"] == status for case in cases)
               for key, status in (("passed", "PASS"), ("failed", "FAIL"), ("skipped", "SKIP"))},
        }
        run = {
            "runId": self.run_id, "report": "index.html", "started": len(cases),
            "passed": counts["passed"], "failures": max(
                counts["failed"] + self.collection_errors, len(self.worker_errors)
            ),
            "skipped": counts["skipped"], "aborted": 0, "exitCode": exit_code,
            "workerErrors": sorted(self.worker_errors),
        }
        github_run = os.getenv("GITHUB_RUN_ID")
        group = f"{github_run}.{_setting('GITHUB_RUN_ATTEMPT', '1')}" if github_run else self.run_id
        manifest = {
            "schemaVersion": 1,
            "project": _setting("ANT_REPORT_PROJECT", _setting("GITHUB_REPOSITORY", "Ant Python")),
            "branch": _setting("ANT_REPORT_BRANCH", _setting("GITHUB_REF_NAME", "")),
            "commit": _setting("ANT_REPORT_COMMIT", _setting("GITHUB_SHA", "")),
            "group": _setting("ANT_REPORT_GROUP", group),
            "scope": _setting("ANT_REPORT_SCOPE", "python"),
            "environment": "Default",
            "startedAt": self.started_at,
            "shard": 1, "expectedShards": 1,
            "browsers": ["CHROMIUM"] if any(c["platform"] == "CHROMIUM" for c in cases) else [],
            "selection": {"rerun": False, **dict.fromkeys(
                ("suites", "excludeSuites", "tags", "excludeTags"), []
            )},
            "cases": cases,
        }
        result = {"schemaVersion": 1, "run": run, "dashboard": counts, "manifest": manifest}
        cards = "".join(
            f"<div><span>{label}</span><b>{counts[key]}</b></div>"
            for key, label in (("total", "Total"), ("passed", "Passed"),
                               ("failed", "Failed"), ("skipped", "Skipped"))
        )
        body = "".join(rows) or "<p>No completed test cases.</p>"
        html = f"""<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Ant Test Report</title>
<style>
:root {{ color-scheme: light dark; font: 16px/1.55 system-ui; }}
body {{ max-width: 65rem; margin: 2rem auto; padding: 0 1rem; }}
.totals {{ display: grid; grid-template-columns: repeat(auto-fit,minmax(7rem,1fr)); gap: .75rem; }}
.totals div, details {{ border: 1px solid GrayText; padding: .65rem .9rem; border-radius: .55rem; }}
.totals b {{ display:block; font-size:1.8rem; }}
details {{ margin: .55rem 0; }} summary {{ cursor:pointer; overflow-wrap:anywhere; }}
details p {{ overflow-wrap:anywhere; }} img {{ max-width:100%; max-height:25rem; object-fit:contain; }}
figure {{ margin:1rem 0; }} strong {{ margin-right:.45rem; }}
.PASS {{ color:light-dark(#14613e,#94e5bb); }} .FAIL {{ color:light-dark(#9d2529,#ffa8a5); }}
</style>
<main><h1>Ant Test Report</h1><p>Run {self.run_id} · Exit code {exit_code}</p>
<p>Collection errors: {self.collection_errors} · Worker errors: {len(self.worker_errors)}</p>
<section class="totals" aria-label="Test totals">{cards}</section>
<h2>Test cases</h2>{body}</main></html>"""
        payload = json.dumps(result, ensure_ascii=True, indent=2).encode("utf-8")
        self.output.mkdir(parents=True, exist_ok=True)
        with NamedTemporaryFile(dir=self.output, delete=False) as temporary:
            temporary_path = Path(temporary.name)
        try:
            with ZipFile(temporary_path, "w", ZIP_DEFLATED) as archive:
                archive.writestr("index.html", html)
                archive.writestr("result.json", payload)
                for name, content in files.items():
                    archive.writestr(name, content)
            temporary_path.replace(self.output / "ant-report.zip")
        finally:
            temporary_path.unlink(missing_ok=True)
