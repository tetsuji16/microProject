# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
import json
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

from scripts.mutation_summary import summarize


class MutationSummaryTest(unittest.TestCase):
	def test_outcomes_and_limit(self):
		with tempfile.TemporaryDirectory() as tmp:
			folder = Path(tmp)
			statuses = ["KILLED", "NO_COVERAGE", "TIMED_OUT", "RUN_ERROR"] + ["SURVIVED"] * 8
			rows = [f'<mutation status="{status}"><mutatedClass>A</mutatedClass>'
				'<mutatedMethod>sum</mutatedMethod><lineNumber>9</lineNumber>'
				'<mutator>MathMutator</mutator></mutation>' for status in statuses]
			(folder / "mutations.xml").write_text("<mutations>" + "".join(rows) + "</mutations>")
			summary, errors = summarize(folder, {"A"})
			self.assertEqual(errors, 1)
			self.assertLessEqual(len(summary.splitlines()), 10)
			self.assertIn("Generated 12, killed 1, survived 8, uncovered 1, timed out 1, execution errors 1", summary)
			self.assertIn("selected contract classes only", summary)
			self.assertIn("A.sum:9 MathMutator", summary)
			self.assertEqual([r["status"] for r in json.loads((folder / "details.json").read_text())], statuses)
			with self.assertRaises(ValueError):
				summarize(folder, {"A", "B"})

	def test_bad_or_missing_reports(self):
		with tempfile.TemporaryDirectory() as tmp:
			folder = Path(tmp)
			with self.assertRaises(ValueError):
				summarize(folder, set())
			with self.assertRaises(FileNotFoundError):
				summarize(folder, {"A"})
			for xml in ("<mutations/>", "<broken>"):
				(folder / "mutations.xml").write_text(xml)
				with self.assertRaises((ValueError, ET.ParseError)):
					summarize(folder, {"A"})
