# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts import affected


class ImpactTest(unittest.TestCase):
	def test_contracts(self):
		affected.check_contracts()
		with patch.dict(affected.CONTRACTS, {"ui": (set(), "views")}):
			with self.assertRaises(ValueError):
				affected.check_contracts()

	def test_runtime(self):
		self.assertEqual(affected.select(["modules/microproject_exchange/src/main/A.java"])[0],
			{"exchange", "ui"})

	def test_transitive(self):
		self.assertEqual(affected.select(["modules/microproject_core/src/test/A.java"])[0],
			{"core", "exchange", "application", "reports", "ui"})

	def test_unknown(self):
		for path in ["build.gradle.kts", "modules/microproject_new/src/main/X",
				"modules/microproject_ui/src/guiTest/Test.java"]:
			self.assertEqual(affected.select([path])[0], set(affected.CONTRACTS))

	def test_missing_base(self):
		with patch("sys.argv", ["affected.py", "--run"]), patch.object(
				affected, "changes", side_effect=ValueError("missing")), patch.object(
				subprocess, "call", return_value=7) as run:
			self.assertEqual(affected.main(), 7)
			self.assertEqual(run.call_args.args[0][-1], "test")

	def test_worktree(self):
		with tempfile.TemporaryDirectory() as tmp, patch.object(affected, "ROOT", Path(tmp)):
			git = affected.git
			git("init", "-q")
			old = Path(tmp, "old name")
			old.write_text("x")
			git("add", ".")
			git("-c", "user.name=Test", "-c", "user.email=test@example.invalid",
				"commit", "-qm", "base")
			self.assertFalse(affected.changes("HEAD"))
			git("mv", "old name", "new")
			Path(tmp, "untracked").write_text("y")
			self.assertEqual(affected.changes("HEAD"), {"old name", "new", "untracked"})
