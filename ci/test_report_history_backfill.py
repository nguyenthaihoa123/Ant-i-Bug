"""Regression coverage for Quickstart ZIPs published before the history workflow."""

from importlib.machinery import SourceFileLoader
from importlib.util import module_from_spec, spec_from_loader
import io
import json
from pathlib import Path
import unittest
from zipfile import ZipFile


loader = SourceFileLoader("collector", str(Path(__file__).with_name("collect-report-history.py")))
collector = module_from_spec(spec_from_loader(loader.name, loader))
loader.exec_module(collector)


class QuickstartBackfillTest(unittest.TestCase):
    def test_pre_manifest_report_cannot_be_assigned_to_a_run(self):
        self.assertFalse(self.matches({"run": {}, "dashboard": {}}))

    def test_report_belongs_to_the_exact_run_and_attempt(self):
        manifest = {
            "schemaVersion": 1, "project": "owner/repo", "branch": "main", "commit": "012345",
            "group": "100.1", "shard": 1, "expectedShards": 1,
        }
        self.assertTrue(self.matches({"manifest": manifest}))
        self.assertFalse(self.matches({"manifest": {**manifest, "group": "100.2"}}))
        self.assertFalse(self.matches({"manifest": {**manifest, "commit": "6789ab"}}))

    @staticmethod
    def matches(data):
        source = {"key": {"runId": 100, "attempt": 1}, "branch": "main", "commit": "012345", "expectedShards": 1}
        stream = io.BytesIO()
        with ZipFile(stream, "w") as archive:
            archive.writestr("result.json", json.dumps(data))
        return collector.matches_legacy_quickstart(stream.getvalue(), "owner/repo", source, 1)


class CrossRuntimeHistoryTest(unittest.TestCase):
    def test_partial_rerun_does_not_reuse_previous_attempt_artifacts(self):
        class Actions:
            def get(self, path):
                assert path == "/runs/100/attempts/1"
                return {"created_at": "2026-12-01T00:00:00Z", "conclusion": "failure"}

        run = {"id": 100, "run_attempt": 2, "head_sha": "commit",
               "created_at": "2026-12-02T00:00:00Z", "conclusion": "success"}
        artifacts = [{"id": index, "name": f"ant-ci-{scope}-a1.zip", "expired": False}
                     for index, scope in enumerate(collector.CROSS_RUNTIME_SCOPES, 1)]
        artifacts.append({"id": 4, "name": "ant-ci-python-linux-a2.zip", "expired": False})
        rows = collector.make_inputs(Actions(), run, collector.CROSS_RUNTIME_WORKFLOW,
                                     1, "cross-runtime", "main", artifacts)
        self.assertEqual(6, len(rows))
        lookups = {(row["key"]["attempt"], row["key"]["scope"]): files for row, files in rows}
        self.assertEqual(4, lookups[(2, "python-linux")][1]["id"])
        self.assertEqual({}, lookups[(2, "python-windows")])
        self.assertEqual({}, lookups[(2, "java-linux")])
        self.assertTrue(collector.ready(rows, "commit", "cross-runtime"))
        split = [(source, files) for source, files in rows if not (
            source["key"]["attempt"] == 1 and source["key"]["scope"] == "python-linux")]
        self.assertFalse(collector.ready(split, "commit", "cross-runtime"))
