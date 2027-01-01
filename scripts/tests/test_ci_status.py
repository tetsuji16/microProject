# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

from scripts import ci_status as ci


class StatusTest(unittest.TestCase):
	def setUp(self):
		tmp = tempfile.TemporaryDirectory()
		self.addCleanup(tmp.cleanup)
		self.folder = Path(tmp.name)
		self.sha = "a"*40
		self.run = dict(head_sha=self.sha, head_branch="feature", id=12, workflow_id=1,
			run_attempt=2, pull_requests=[dict(number=42)], conclusion="success")
		self.jobs = [dict(id=i, run_id=12, run_attempt=2, name=name, head_sha=self.sha,
			status="completed", conclusion="success", token="private") for i, name in enumerate(sorted(ci.REQUIRED))]
		self.logs = Mock(return_value=["failure"])

	def get(self, path):
		if path.endswith("/pulls/42"):
			return dict(head=dict(sha=self.sha, ref="feature"))
		if "/jobs?" in path:
			self.assertIn("/12/attempts/2/", path)
			return dict(jobs=self.jobs, total_count=len(self.jobs))
		return dict(workflow_runs=[self.run, dict(self.run, id=11)], total_count=2)

	def poll(self):
		return ci.poll("owner/repo", 42, self.folder, self.get, self.logs)

	def test_unchanged(self):
		results = [self.poll() for _ in range(10)]
		self.assertEqual(1, sum(bool(lines) for code, lines in results))
		self.assertEqual({0}, {code for code, _ in results})
		self.logs.assert_not_called()
		for file in self.folder.rglob("*"):
			if file.is_file():
				self.assertNotIn("private", file.read_text())

	def test_attempt(self):
		self.jobs.append(dict(self.jobs[0], id=90, run_attempt=1))
		self.jobs[0]["conclusion"] = "failure"
		self.assertEqual(1, self.poll()[0])
		self.assertEqual((1, []), self.poll())
		self.logs.assert_called_once_with("owner/repo", 0)
		self.jobs[0]["conclusion"] = "cancelled"
		self.assertEqual(1, self.poll()[0])
		self.jobs.pop(0)
		self.assertEqual(2, self.poll()[0])
		self.sha = "b"*40
		self.assertEqual(2, self.poll()[0])

	def test_unavailable(self):
		with self.assertRaises(ci.Unavailable):
			ci.poll("owner/repo", 42, self.folder, lambda _: {})
		with patch.object(ci, "poll", side_effect=[ci.Unavailable(450), (2, []), (0, [])]), \
				patch.object(ci.time, "sleep") as sleep, patch("builtins.print"):
			self.assertEqual(0, ci.watch("owner/repo", 42, self.folder, True))
			self.assertEqual([450, 30], [call.args[0] for call in sleep.call_args_list])
