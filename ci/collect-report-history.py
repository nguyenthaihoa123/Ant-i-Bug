"""Collect portable reports from the approved GitHub Actions workflows."""

import argparse
from datetime import datetime, timedelta, timezone
import hashlib
import io
import json
import os
from pathlib import Path
import sys
from time import sleep
from urllib.error import HTTPError
from urllib.parse import urlencode, urlparse
from urllib.request import HTTPRedirectHandler, Request, build_opener
from zipfile import BadZipFile, ZipFile


WORKFLOWS = {
    "ant.yml": ("Ant verification", 2, "smoke"),
    "ant-quickstart.yml": ("Ant Quickstart", 1, "quickstart"),
}
CROSS_RUNTIME_FILE = "ant-python.yml"
CROSS_RUNTIME_WORKFLOW = "Ant Python verification"
CROSS_RUNTIME_SCOPES = ("java-linux", "python-linux", "python-windows")
WINDOW = timedelta(days=30)
MAX_DOWNLOAD = 64 * 1024 * 1024


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class Actions:
    def __init__(self, repo, token):
        self.base = f"https://api.github.com/repos/{repo}/actions"
        self.client = build_opener(NoRedirect)
        self.token = token

    def request(self, path):
        return self.client.open(Request(self.base + path, headers={
            "Authorization": "Bearer " + self.token, "Accept": "application/vnd.github+json",
        }), timeout=30)

    def list(self, path, field, **filters):
        for page in range(1, 11):
            query = urlencode({**filters, "per_page": 100, "page": page})
            with self.request(path + "?" + query) as response:
                body = json.load(response)
                if body["total_count"] > 1000:
                    raise ValueError("Actions query exceeded 1,000 results")
                yield from body[field]
                if len(body[field]) < 100:
                    return

    def get(self, path):
        with self.request(path) as response:
            return json.load(response)

    def artifact(self, artifact, member):
        try:
            response = self.request(f"/artifacts/{artifact['id']}/zip")
        except HTTPError as error:
            if error.code in (404, 410):
                return None
            if error.code not in (301, 302, 303, 307, 308):
                raise
            target = error.headers.get("Location")
            if not target or urlparse(target).scheme != "https":
                raise ValueError("Expected an HTTPS artifact download URL")
            # The signed storage URL only needs an anonymous request.
            response = self.client.open(target, timeout=45)
        with response:
            data = response.read(MAX_DOWNLOAD + 1)
        if len(data) > MAX_DOWNLOAD:
            raise ValueError(f"Artifact {artifact['id']} exceeds the download limit")
        content = data
        if data.startswith(b"PK"):
            with ZipFile(io.BytesIO(data)) as archive:
                if not member.endswith(".zip") or "result.json" not in archive.namelist():
                    content = read_member(data, member)
        digest = artifact.get("digest")
        if digest and not any(digest == "sha256:" + hashlib.sha256(payload).hexdigest()
                              for payload in (data, content)):
            raise ValueError(f"Artifact {artifact['id']} did not match its SHA-256")
        return content


def read_member(data, name):
    with ZipFile(io.BytesIO(data)) as archive:
        matches = [info for info in archive.infolist() if info.filename == name]
        if len(matches) != 1 or matches[0].file_size > MAX_DOWNLOAD:
            raise ValueError(f"Expected exactly one {name} in the artifact")
        return archive.read(matches[0])


def snapshot_name(branch):
    return f"ant-report-history-{branch}.json"


def previous_snapshot(api, repo, branch):
    name = snapshot_name(branch)
    artifacts = api.list("/artifacts", "artifacts", name=name)
    for artifact in sorted(artifacts, key=lambda entry: (entry["created_at"], entry["id"]), reverse=True):
        if artifact["expired"]:
            continue
        workflow_run = artifact.get("workflow_run") or {}
        if workflow_run.get("head_branch") != branch:
            continue
        run = api.get(f"/runs/{workflow_run['id']}")
        expected = {"ant-report-history.yml"} if branch == "main" else {"ant.yml", CROSS_RUNTIME_FILE}
        path = run.get("path", "").split("@")[0]
        if (run.get("head_repository") or {}).get("full_name") != repo or (
                path not in {".github/workflows/" + file for file in expected}):
            continue
        data = api.artifact(artifact, name)
        if data is not None:
            return json.loads(data)
    return None


def discover(api, repo, branch, as_of, preview_sha):
    inputs = []
    selected = {}
    definitions = {**WORKFLOWS, CROSS_RUNTIME_FILE: (CROSS_RUNTIME_WORKFLOW, 1, "cross-runtime")}
    for file, (workflow, count, kind) in definitions.items():
        start = as_of - WINDOW
        while start < as_of:
            # Bound the API search and permit an overlap at the timestamp boundary.
            end = min(as_of, start + timedelta(days=7))
            query = "..".join(value.isoformat(timespec="seconds").replace("+00:00", "Z") for value in (start, end))
            runs = api.list(f"/workflows/{file}/runs", "workflow_runs", branch=branch, created=query)
            for run in runs:
                run_id = run["id"]
                if run_id in selected or run["event"] not in ("push", "workflow_dispatch"):
                    continue
                if (run.get("head_repository") or {}).get("full_name") != repo:
                    continue
                if run["status"] != "completed" and run["head_sha"] != preview_sha:
                    continue
                artifacts = list(api.list(f"/runs/{run_id}/artifacts", "artifacts"))
                selected[run_id] = make_inputs(api, run, workflow, count, kind, branch, artifacts)
            start = end
    for rows in selected.values():
        inputs.extend(rows)
    return inputs


def make_inputs(api, run, workflow, count, kind, branch, artifacts):
    active_attempt = run["run_attempt"]
    active_artifacts = {item["name"]: item for item in artifacts if not item["expired"]}
    inputs = []
    for attempt in range(1, active_attempt + 1):
        execution = run if attempt == active_attempt else api.get(f"/runs/{run['id']}/attempts/{attempt}")
        source = {
            "key": {"workflow": workflow, "runId": run["id"], "attempt": attempt},
            "branch": branch, "commit": run["head_sha"],
            "startedAt": execution.get("run_started_at") or execution["created_at"],
            "conclusion": execution["conclusion"], "expectedShards": count,
        }
        if kind == "cross-runtime":
            for scope in CROSS_RUNTIME_SCOPES:
                name = f"ant-ci-{scope}-a{attempt}.zip"
                item = active_artifacts.get(name)
                scoped = {**source, "key": {**source["key"], "scope": scope}}
                inputs.append((scoped, {1: item} if item else {}))
            continue
        matches = {}
        for shard in range(1, count + 1):
            name = f"ant-ci-{kind}-a{attempt}-s{shard}.zip"
            if kind == "quickstart" and attempt == active_attempt == 1 and name not in active_artifacts:
                name = "ant-report.zip"
            if name in active_artifacts:
                matches[shard] = active_artifacts[name]
        inputs.append((source, matches))
    return inputs


def ready(inputs, sha, preview_source="java"):
    if preview_source == "cross-runtime":
        matched = {}
        for source, artifacts in inputs:
            key = source["key"]
            if source["commit"] == sha and key["workflow"] == CROSS_RUNTIME_WORKFLOW and 1 in artifacts:
                matched.setdefault((key["runId"], key["attempt"]), set()).add(key["scope"])
        return any(scopes == set(CROSS_RUNTIME_SCOPES) for scopes in matched.values())
    return all(any(source["commit"] == sha and source["key"]["workflow"] == workflow
                   and len(artifacts) == expected for source, artifacts in inputs)
               for workflow, expected, _ in WORKFLOWS.values())


def matches_legacy_quickstart(data, repo, source, shard):
    try:
        with ZipFile(io.BytesIO(data)) as archive:
            info = archive.getinfo("result.json")
            if info.file_size > 16 * 1024 * 1024:
                return False
            result = json.loads(archive.read(info))
    except (BadZipFile, KeyError, ValueError):
        return False
    manifest = result.get("manifest") if isinstance(result, dict) else None
    key = source["key"]
    expected = {
        "schemaVersion": 1, "project": repo, "branch": source["branch"], "commit": source["commit"],
        "group": f"{key['runId']}.{key['attempt']}", "shard": shard, "expectedShards": source["expectedShards"],
    }
    return isinstance(manifest, dict) and all(manifest.get(field) == value for field, value in expected.items())


def collect(args, api):
    as_of = datetime.now(timezone.utc)
    inputs = discover(api, args.repo, args.branch, as_of, args.preview_sha)
    if args.preview_sha:
        for _ in range(6):
            if ready(inputs, args.preview_sha, args.preview_source):
                break
            sleep(15)
            as_of = datetime.now(timezone.utc)
            inputs = discover(api, args.repo, args.branch, as_of, args.preview_sha)
        if not ready(inputs, args.preview_sha, args.preview_source):
            raise ValueError(f"Missing expected CI report ZIPs for the {args.preview_source} preview")
    previous = previous_snapshot(api, args.repo, args.branch)
    folder = args.output / "inputs"
    folder.mkdir(parents=True, exist_ok=False)
    collected = []
    for source, artifacts in inputs:
        files = {}
        for shard, artifact in artifacts.items():
            name = artifact["name"]
            data = api.artifact(artifact, name)
            if data is None:
                continue
            if name == "ant-report.zip" and not matches_legacy_quickstart(data, args.repo, source, shard):
                print(f"Skipped older Quickstart artifact {artifact['id']} without a matching manifest.")
                continue
            key = source["key"]
            scope = f"-{key['scope']}" if key.get("scope") else ""
            filename = f"{key['runId']}-a{key['attempt']}{scope}-s{shard}.zip"
            (folder / filename).write_bytes(data)
            files[shard] = filename
        collected.append({"source": source, "archives": files})
    context = {"schemaVersion": 1, "repo": args.repo, "branch": args.branch, "asOf": as_of.isoformat(),
               "inputs": collected, "previous": previous}
    (args.output / "collection.json").write_text(json.dumps(context), encoding="utf-8")
    print(f"Collected {sum(len(row['archives']) for row in collected)} ZIPs for {len(collected)} run attempts.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--branch", required=True)
    parser.add_argument("--preview-sha")
    parser.add_argument("--preview-source", choices=("java", "cross-runtime"), default="java")
    args = parser.parse_args()
    try:
        collect(args, Actions(args.repo, os.environ["GH_TOKEN"]))
    except HTTPError as error:
        # A failed storage request URL can contain a temporary credential.
        sys.exit(f"GitHub artifact request failed: HTTP {error.code}")
