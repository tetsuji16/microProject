# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Tests for the clean-worktrees skill script on a throwaway repository."""

import importlib.util
import io
import os
import subprocess
import sys
import tempfile
import time
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[2] / ".claude/skills/clean-worktrees/scripts/worktrees.py"
spec = importlib.util.spec_from_file_location("clean_worktrees", SCRIPT)
worktrees = importlib.util.module_from_spec(spec)
spec.loader.exec_module(worktrees)


class CleanWorktreesTest(unittest.TestCase):
	def setUp(self):
		temp = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
		self.addCleanup(temp.cleanup)
		self.root = Path(os.path.realpath(temp.name))
		self.main = self.root / "main"
		self.git("init", "-q", "--bare", "-b", "master", str(self.root / "origin.git"), cwd=self.root)
		self.git("init", "-q", "-b", "master", str(self.main), cwd=self.root)
		(self.main / "file.txt").write_text("base\n")
		(self.main / ".gitignore").write_text("build/\n")
		self.git("add", "-A")
		self.commit("base")
		self.git("remote", "add", "origin", str(self.root / "origin.git"))
		self.git("push", "-q", "-u", "origin", "master")
		self.heads = {}
		previous = os.getcwd()
		self.addCleanup(os.chdir, previous)
		os.chdir(self.main)

	def git(self, *args, cwd=None):
		return subprocess.run(("git", *args), cwd=cwd or self.main, check=True, capture_output=True, text=True).stdout.strip()

	def commit(self, message, cwd=None):
		self.git("-c", "user.name=t", "-c", "user.email=t@example.invalid", "commit", "-q", "--allow-empty", "-m", message, cwd=cwd)

	def tree(self, name, state=None, path=None):
		"""Add a worktree with one commit of its own; state records it as a pull request."""
		path = path or self.root / name
		self.git("worktree", "add", "-q", "-b", name, str(path))
		self.commit(name, cwd=path)
		if state:
			self.heads[self.git("rev-parse", "HEAD", cwd=path)] = (len(self.heads) + 1, state)
		return path

	def age(self, *recent):
		old = time.time() - 10 * 86400
		for folder in (self.main / ".git/worktrees").iterdir():
			if folder.name not in recent:
				for file in folder.rglob("*"):
					if file.is_file():
						os.utime(file, (old, old))

	def run_script(self, *args):
		out = io.StringIO()
		with mock.patch.object(worktrees, "pull_requests", lambda repo: self.heads), \
				mock.patch.object(sys, "argv", ["worktrees.py", *args]), redirect_stdout(out):
			self.assertEqual(0, worktrees.main())
		return out.getvalue()

	def branches(self):
		return set(self.git("for-each-ref", "refs/heads", "--format=%(refname:short)").split())

	def test_dry_run_changes_nothing(self):
		merged = self.tree("merged", "merged")
		self.age()
		before = self.branches()
		self.assertIn("safe branches", self.run_script("--branches"))
		self.assertTrue(merged.exists())
		self.assertEqual(before, self.branches())

	def test_apply_removes_only_safe_worktrees(self):
		gone = [self.tree("merged", "merged"), self.tree("closed", "closed")]
		dirty = self.tree("dirty", "merged")
		(dirty / "file.txt").write_text("changed\n")
		untracked = self.tree("untracked", "merged")
		(untracked / "new.txt").write_text("new\n")
		locked = self.tree("locked", "merged")
		self.git("worktree", "lock", str(locked))
		parent = self.tree("parent", "merged")
		self.tree("child", "open", parent / "build/child")
		kept = [dirty, untracked, locked, parent, parent / "build/child",
			self.tree("unpublished"), self.tree("open", "open"), self.tree("recent", "merged")]
		self.age("recent")
		self.run_script("--apply")
		self.assertEqual([], [p.name for p in gone if p.exists()])
		self.assertEqual([], [p.name for p in kept if not p.exists()])

	def test_deleted_branches_are_recorded_and_restorable(self):
		self.tree("merged", "merged")
		self.tree("unpublished")
		sha = self.git("rev-parse", "merged")
		self.age()
		self.run_script("--apply", "--branches")
		self.assertEqual({"master", "unpublished"}, self.branches())
		self.assertIn(f"merged\t{sha}", (self.main / "build/worktrees-removed.tsv").read_text(encoding="utf-8"))
		self.git("branch", "merged", sha)


if __name__ == "__main__":
	unittest.main()
