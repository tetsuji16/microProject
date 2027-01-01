# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
import json
from pathlib import Path
import tempfile
import unittest

from scripts.gradle_summary import Run, reports, rerun, summarize


class SummaryTest(unittest.TestCase):
	def setUp(self):
		temp = tempfile.TemporaryDirectory()
		self.addCleanup(temp.cleanup)
		self.root = Path(temp.name)
		self.log = Run(self.root).log
		self.log.touch()
		self.xml = self.root / "modules/microproject_ui/build/test-results/test/TEST-A.xml"
		self.xml.parent.mkdir(parents=True)

	def result_for(self, code=0, before=None):
		return summarize(self.root, self.log, {"ui": ()}, before or {}, code)

	def test_groups(self):
		cases = "".join(f'<testcase classname="a.Test" name="case[{i}]"><failure type="Error" '
			f'message="{cause}">at com.microproject.A.test(A.java:2)</failure></testcase>'
			for i, cause in enumerate(["same"] * 100 + ["other"]))
		self.xml.write_text(f'<testsuite tests="101" failures="101" errors="0" skipped="0">{cases}</testsuite>')
		code, summary = self.result_for(7)
		self.assertEqual(7, code)
		self.assertIn("2 failure groups", summary)
		self.assertIn("100 failures (100 cases)", summary)
		self.assertEqual(100, len(json.loads(self.log.with_suffix(".json").read_text())[0]["cases"]))

	def test_stale(self):
		self.xml.write_text('<testsuite tests="1" failures="0" errors="0" skipped="0"><testcase/></testsuite>')
		before = dict(reports(self.root, ["ui"]))
		self.assertNotEqual(0, self.result_for(before=before)[0])
		self.log.write_text("> Task :microproject_ui:test UP-TO-DATE\n")
		code, summary = self.result_for(before=before)
		self.assertEqual(0, code)
		self.assertLessEqual(len(summary.splitlines()), 5)
		self.assertIn(".\\gradlew.bat", rerun("ui", "a.Test", True))
		self.assertIn("./gradlew ", rerun("ui", "a.Test", False))

	def test_failure(self):
		for message, label in [("Could not resolve", "Dependency"), ("A.java:12: error:", "Compilation")]:
			self.log.write_text(message + " C:\\Users\\private\\x /home/private/y token=private" + "x"*3000)
			code, output = self.result_for(12)
			self.assertEqual(12, code)
			self.assertLess(len(output), 2000)
			self.assertIn(label, output)
			self.assertNotIn("private", output)
