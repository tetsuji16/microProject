# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
import subprocess
import tempfile
import unittest

from scripts.work_summary import main


class WorkTest(unittest.TestCase):
	def setUp(self):
		tmp = tempfile.TemporaryDirectory()
		self.addCleanup(tmp.cleanup)
		self.root = Path(tmp.name).resolve()
		self.git("init", "-q")
		(self.root / "src").mkdir()
		self.file = self.root / "src/a"
		self.file.write_text("original")
		self.git("add", "src")
		self.git("-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-qm", "base")

	def git(self, *args):
		subprocess.run(["git", *args], cwd=self.root, check=True)

	def invoke(self, *args):
		with redirect_stdout(StringIO()) as output:
			self.assertEqual(0, main(list(args), self.root))
		return output.getvalue()

	def save(self, *args):
		return self.invoke("save", "1", "--path", "src", "--base", "HEAD", "--result", "OK", *args)

	def test_changes(self):
		self.save()
		self.assertIn("保存時と一致", self.invoke("show", "1"))
		self.file.write_text("changed")
		self.assertIn("unstaged", self.invoke("show", "1"))
		self.save()
		self.git("add", "src")
		self.assertIn("staged", self.invoke("show", "1"))
		self.save()
		(self.root / "src/b").write_text("new")
		self.assertIn("untracked", self.invoke("show", "1"))
		self.assertIn("過去の結果", self.invoke("show", "1"))

	def test_safe(self):
		output = self.save("--command", "echo marker > " + str(self.root / "marker"),
			"--decision", "/home/private/a private@example.org\nraw log",
			"--remaining", "x"*3000, "--evidence", "C:\\Users\\private\\result")
		self.assertEqual(output, self.invoke("show", "1"))
		self.assertLessEqual(len(output), 1500)
		self.assertNotIn("private", output)
		self.assertNotIn("raw log", output)
		self.assertFalse((self.root / "marker").exists())

	def test_corrupt(self):
		self.assertIn("再検証", self.invoke("show", "1"))
		self.save()
		(self.root / "build/audit/work/1.json").write_text("{")
		self.assertIn("再検証", self.invoke("show", "1"))
