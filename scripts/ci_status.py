# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Report changed GitHub Actions jobs for one pull request. Reviews are separate."""
import argparse
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
import json
from pathlib import Path
import re
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
REQUIRED = {"checklist", "build", "GUI acceptance"}
FAILED = {"failure", "timed_out", "action_required", "startup_failure"}


class Unavailable(Exception):
	def __init__(self, delay=0):
		self.delay = delay


def api(path):
	result = subprocess.run(["gh", "api", "--include", path], capture_output=True)
	headers, _, body = result.stdout.replace(b"\r\n", b"\n").partition(b"\n\n")
	if result.returncode:
		retry = re.search(rb"(?im)^retry-after:\s*(.+)$", headers)
		if retry:
			value = retry[1].decode("ascii").strip()
			if value.isdigit():
				raise Unavailable(int(value))
			raise Unavailable(max(0, (parsedate_to_datetime(value) - datetime.now(timezone.utc)).total_seconds()))
		raise Unavailable()
	return json.loads(body)


def pages(get, path, field):
	separator = "&" if "?" in path else "?"
	page = 1
	while True:
		data = get(f"{path}{separator}per_page=100&page={page}")
		yield from data[field]
		if page * 100 >= data["total_count"]:
			break
		page += 1


def snapshot(get, repo, pr):
	base = f"repos/{repo}"
	head = get(f"{base}/pulls/{pr}")["head"]
	sha = head["sha"]
	if not re.fullmatch("[a-f0-9]{40}", sha):
		raise Unavailable()
	runs = {}
	for run in pages(get, f"{base}/actions/runs?head_sha={sha}&event=pull_request", "workflow_runs"):
		if run["head_sha"] != sha or run["head_branch"] != head["ref"]:
			continue
		if run["pull_requests"] and not any(p["number"] == pr for p in run["pull_requests"]):
			continue
		key = run["workflow_id"]
		if key not in runs or run["id"] > runs[key]["id"]:
			runs[key] = run
	jobs = {}
	for run in runs.values():
		rid, attempt = run["id"], run["run_attempt"]
		url = f"{base}/actions/runs/{rid}/attempts/{attempt}/jobs"
		for job in pages(get, url, "jobs"):
			if job["head_sha"] != sha or job["run_attempt"] != attempt or job["run_id"] != rid:
				continue
			name = job["name"]
			state = job["conclusion"] or job["status"]
			if run["conclusion"] == "cancelled":
				state = "cancelled"
			entry = [rid, attempt, job["id"], state]
			if name not in jobs or entry[:3] > jobs[name][:3]:
				jobs[name] = entry
	if get(f"{base}/pulls/{pr}")["head"]["sha"] != sha:
		raise Unavailable()
	return sha, jobs


def tail(repo, job):
	result = subprocess.run(["gh", "run", "view", "--repo", repo, "--job", str(job), "--log-failed"],
		capture_output=True)
	if result.returncode:
		raise Unavailable()
	return result.stdout.decode(errors="replace").splitlines()[-30:]


def poll(repo, pr, directory, get=api, logs=tail):
	try:
		sha, jobs = snapshot(get, repo, pr)
	except (OSError, ValueError, KeyError, TypeError):
		raise Unavailable() from None
	folder = directory / repo / str(pr)
	folder.mkdir(parents=True, exist_ok=True)
	cache = folder / (sha + ".json")
	current = folder / "head"
	try:
		old = json.loads(cache.read_text()) if current.read_text() == sha else None
	except (OSError, ValueError):
		old = None
	lines = [] if isinstance(old, dict) else [f"#{pr} {sha}"]
	old = old if isinstance(old, dict) else {}
	for name in sorted(set(old) | set(jobs) | REQUIRED):
		if name not in jobs:
			if lines and lines[0].startswith("#") or name in old:
				lines.append(f"{name}: missing")
		elif jobs[name] != old.get(name):
			run, attempt, job, state = jobs[name]
			lines.append(f"{name}: {state} (run {run}, attempt {attempt})")
			if state in FAILED:
				lines.extend(logs(repo, job))
	cache.write_text(json.dumps(jobs, sort_keys=True))
	current.write_text(sha)
	if all(name in jobs and jobs[name][-1] == "success" for name in REQUIRED):
		return 0, lines
	if any(name in jobs and jobs[name][-1] in FAILED | {"cancelled", "skipped", "neutral", "stale"}
			for name in REQUIRED):
		return 1, lines
	return 2, lines


def watch(repo, pr, directory, repeat):
	delay = 30
	unavailable = False
	while True:
		retry = 0
		try:
			code, lines = poll(repo, pr, directory)
			if unavailable:
				lines.insert(0, "CI available")
			unavailable = False
		except (Unavailable, OSError) as error:
			retry = getattr(error, "delay", 0)
			code, lines = 2, [] if unavailable else ["CI unavailable"]
			unavailable = True
		if lines:
			print("\n".join(lines), flush=True)
		if not repeat or code != 2:
			return code
		delay = 30 if lines else delay
		time.sleep(max(delay, retry))
		delay = min(300, delay * 2)


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("pr", type=int)
	parser.add_argument("--watch", action="store_true")
	args = parser.parse_args()
	repo = subprocess.check_output(["gh", "repo", "view", "--json", "nameWithOwner",
		"--jq", ".nameWithOwner"], cwd=ROOT, text=True).strip()
	if not re.fullmatch(r"[\w-]+/[\w.-]+", repo) or repo.split("/")[1] in (".", ".."):
		parser.error("Invalid repository")
	return watch(repo, args.pr, ROOT / "build/audit/ci", args.watch)


if __name__ == "__main__":
	raise SystemExit(main())
