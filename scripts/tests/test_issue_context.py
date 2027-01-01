# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
import unittest
from scripts.issue_context import context, summary


class ContextTest(unittest.TestCase):
	def test_sheet(self):
		data = context(["SpreadSheet.java"], "回帰例: TaskSheetBulkEditRollbackTest.java")
		self.assertEqual(["ui"], data["modules"])
		self.assertIn("atomic rollback", summary(data))
		self.assertIn("*TaskSheet*", data["command"])

	def test_limit(self):
		files = [f"modules/{n}.java" for n in range(100)]
		data = context([])
		data["paths"] = files
		output = summary(data)
		self.assertEqual(output, summary(data))
		self.assertLessEqual(len(output), 2000)
		self.assertIn("92", output)
		self.assertIn("--json", output)

	def test_untrusted(self):
		for path in ("../file", "C:\\file", "/file"):
			with self.assertRaises(ValueError):
				context([path])
		self.assertIn("未確定", summary(context([], "raise Exception(); exit 1")))
