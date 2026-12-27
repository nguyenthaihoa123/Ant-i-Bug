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
