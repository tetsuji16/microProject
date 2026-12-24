#!/usr/bin/env python3
# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Classify git worktrees and local branches, and remove the ones that are safe.

A worktree is safe when it is not the main, current, or a locked one, holds no
other worktree, has no uncommitted or untracked files, has been idle for some
days, and its commit is in origin/master or is the head of a closed pull
request (GitHub keeps those commits). A branch is safe under the same commit
rule when no worktree uses it. Without --apply nothing is changed.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

DEFAULT_REPO = "tetsuji16/microProject"
ENV = {**os.environ, "GIT_OPTIONAL_LOCKS": "0"}


def run(*args: str, cwd: str | None = None) -> subprocess.CompletedProcess:
	return subprocess.run(args, cwd=cwd, env=ENV, capture_output=True, text=True, encoding="utf-8", errors="replace")


def must(*args: str) -> str:
	result = run(*args)
	if result.returncode != 0:
		sys.exit(f"{' '.join(args)}: {result.stderr.strip()}")
	return result.stdout


def key(path: str) -> str:
	return os.path.normcase(os.path.realpath(path))


def list_worktrees() -> list[dict]:
	found: list[dict] = []
	for block in must("git", "worktree", "list", "--porcelain").split("\n\n"):
		entry: dict = {}
		for line in block.splitlines():
			name, _, value = line.partition(" ")
			entry[name] = value or True
		if entry:
			found.append(entry)
	return found


def pull_requests(repo: str) -> dict[str, tuple[int, str]]:
	"""Map each head SHA to (number, state); an open pull request wins."""
	query = '.[] | "\\(.head.sha) \\(.number) \\(if .merged_at then "merged" else .state end)"'
	heads: dict[str, tuple[int, str]] = {}
	for line in must("gh", "api", "--paginate", f"repos/{repo}/pulls?state=all&per_page=100", "--jq", query).splitlines():
		sha, number, state = line.split()
		if sha not in heads or state == "open":
			heads[sha] = (int(number), state)
	return heads


def published(sha: str, heads: dict[str, tuple[int, str]]) -> tuple[bool, str]:
	if sha in heads:
		number, state = heads[sha]
		return state != "open", f"PR #{number} {state}"
	if run("git", "merge-base", "--is-ancestor", sha, "origin/master").returncode == 0:
		return True, "in origin/master"
	return False, "commits not in any PR or master"


def idle_days(path: str) -> float:
	git_dir = run("git", "rev-parse", "--absolute-git-dir", cwd=path).stdout.strip()
	times = [os.path.getmtime(p) for p in (Path(git_dir, n) for n in ("HEAD", "index", "logs/HEAD")) if p.exists()]
	return (time.time() - max(times)) / 86400 if git_dir and times else 0.0


def classify(tree: dict, main: str, current: str, paths: list[str], heads: dict, days: float) -> tuple[str, str]:
	path = tree["worktree"]
	mine = key(path)
	if mine == main:
		return "keep", "main worktree"
	if current == mine or current.startswith(mine + os.sep):
		return "keep", "current directory"
	if "locked" in tree:
		return "keep", "locked"
	if not os.path.isdir(path):
		return "missing", "folder is gone or not reachable"
	if any(other.startswith(mine + os.sep) for other in paths):
		return "keep", "contains another worktree"
	status = run("git", "status", "--porcelain", "--untracked-files=normal", cwd=path)
	if status.returncode != 0:
		return "keep", "git status failed"
	if status.stdout.strip():
		return "keep", "uncommitted or untracked files"
	ok, reason = published(tree["HEAD"], heads)
	if not ok:
		return "keep", reason
	if idle_days(path) < days:
		return "keep", f"used within {days:g} days"
	return "safe", reason


def main() -> int:
	parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
	parser.add_argument("--apply", action="store_true", help="remove the safe worktrees")
	parser.add_argument("--branches", action="store_true", help="also report, and with --apply delete, safe local branches")
	parser.add_argument("--days", type=float, default=3, help="idle days required (default: 3)")
	parser.add_argument("--repo", default=DEFAULT_REPO)
	args = parser.parse_args()
	if hasattr(sys.stdout, "reconfigure"):
		sys.stdout.reconfigure(encoding="utf-8")

	must("git", "fetch", "--quiet", "origin", "master")
	heads = pull_requests(args.repo)
	trees = list_worktrees()
	paths = [key(tree["worktree"]) for tree in trees]
	current = key(os.getcwd())
	with ThreadPoolExecutor(max_workers=8) as pool:
		results = list(pool.map(lambda t: classify(t, paths[0], current, paths, heads, args.days), trees))

	out = Path(trees[0]["worktree"], "build")
	out.mkdir(exist_ok=True)
	with open(out / "worktrees.tsv", "w", encoding="utf-8") as report:
		for tree, (state, reason) in sorted(zip(trees, results), key=lambda pair: pair[1]):
			report.write(f"{state}\t{reason}\t{tree.get('branch', 'detached')}\t{tree['worktree']}\n")
	print(f"worktrees: {len(trees)}")
	for (state, reason), count in Counter((s, re.sub(r" #\d+", "", r)) for s, r in results).most_common():
		print(f"  {count:4} {state:8} {reason}")

	if args.apply:
		removed = 0
		for tree, (state, _) in zip(trees, results):
			if state != "safe":
				continue
			result = run("git", "worktree", "remove", tree["worktree"])
			if result.returncode == 0:
				removed += 1
			else:
				print(f"  not removed: {tree['worktree']}: {result.stderr.strip()}")
		print(f"removed worktrees: {removed}")

	if args.branches:
		used = {tree.get("branch") for tree in list_worktrees()}
		safe = []
		for line in must("git", "for-each-ref", "refs/heads", "--format=%(refname) %(objectname)").splitlines():
			ref, sha = line.split()
			if ref not in used and ref != "refs/heads/master" and published(sha, heads)[0]:
				safe.append((ref.removeprefix("refs/heads/"), sha))
		print(f"safe branches: {len(safe)}")
		if args.apply and safe:
			with open(out / "worktrees-removed.tsv", "a", encoding="utf-8") as log:
				for name, sha in safe:
					log.write(f"{name}\t{sha}\n")
					log.flush()
					result = run("git", "update-ref", "-d", f"refs/heads/{name}", sha)
					if result.returncode != 0:
						print(f"  not deleted: {name}: {result.stderr.strip()}")
	return 0


if __name__ == "__main__":
	sys.exit(main())
