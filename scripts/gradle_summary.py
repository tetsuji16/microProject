# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Collect evidence for one Gradle invocation."""
from collections import Counter, defaultdict
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

if __package__:
	from .verify_gradle_unit_test_reports import read_report
else:
	from verify_gradle_unit_test_reports import read_report


def clean(text):
	text = re.sub(r"(?i)(?:[a-z]:)?[/\\](?:users|home)[/\\][^/\\\s]+|/root\b", "~", text)
	text = re.sub(r"(?i)(?:authorization|bearer|password|secret|token|api[_-]?key)\s*[:= ]+.*", "***", text)
	text = re.sub(r"(?i)(?:gh[pousr]_|github_pat_|sk-)\S+|https?://\S+@", "***", text)
	return " ".join(text.split())


def failure_key(node):
	trace = node.text or ""
	frame = re.search(r"\bat (com\.microproject\.[\w.$]+)", trace)
	cause = re.search(r"(?m)^\s*Caused by:\s*(.+)", trace)
	message = cause[1] if cause else node.get("message") or trace.split("\n")[0]
	message = re.sub(r"0x[\da-fA-F]+|@[0-9a-fA-F]{6,}|\[\d+\]", "#", clean(message))
	return clean(node.get("type", "?")), frame[1] if frame else "-", message


def rerun(module, name, windows):
	wrapper = ".\\gradlew.bat" if windows else "./gradlew"
	if not re.fullmatch(r"[\w.$]+", name):
		return ""
	return f"{wrapper} :microproject_{module}:test --tests '{name}'"


def reports(root, plan):
	for module in sorted(plan):
		folder = root / f"modules/microproject_{module}/build/test-results/test"
		for path in sorted(folder.glob("TEST-*.xml")):
			stat = path.stat()
			yield path, (stat.st_mtime_ns, stat.st_ctime_ns, stat.st_size)


def summarize(root, log, plan, before, code):
	groups = defaultdict(Counter)
	verified = set()
	reused = set()
	reason = ""
	with log.open(encoding="utf-8", errors="replace") as stream:
		for line in stream:
			match = re.match(r"> Task :microproject_(\w+):test (UP-TO-DATE|FROM-CACHE)\s*$", line)
			if match:
				reused.add(match[1])
			if not reason and re.search(r"Could not resolve|Could not find .*:|Could not download", line):
				reason = "Dependency resolution: " + clean(line)[:220]
			if not reason and re.search(r"compile\w*Java FAILED|\.java:\d+: error:", line):
				reason = "Compilation: " + clean(line)[:220]
	invalid = False
	for path, stamp in reports(root, plan):
		module = path.parents[3].name.removeprefix("microproject_")
		if before.get(path) == stamp and module not in reused:
			continue
		try:
			result = read_report(path)
			if result.passed + result.errors + result.failures:
				verified.add(module)
			if result.failures or result.errors:
				for case in ET.parse(path).iter("testcase"):
					for node in case:
						if node.tag in ("failure", "error"):
							groups[failure_key(node)][module, case.get("classname", ""), case.get("name", "")] += 1
		except (ValueError, ET.ParseError, OSError):
			invalid = True
	missing = sorted(set(plan) - verified)
	status = code or int(bool(groups or missing or invalid))
	lines = [f"Gradle exit {code} / {len(verified)} modules / {len(groups)} failure groups",
		f"Log: {log.relative_to(root).as_posix()}"]
	if reason and status:
		lines.append(reason)
	if missing or invalid:
		lines.append("Missing or invalid current XML: " + ", ".join(missing))
	if groups:
		detail = log.with_suffix(".json")
		detail.write_text(json.dumps([dict(key=key, cases=[[m, clean(c), clean(n), count]
			for (m, c, n), count in cases.items()]) for key, cases in groups.items()],
			ensure_ascii=False, indent=2), encoding="utf-8")
		lines.append("Counts: " + detail.relative_to(root).as_posix())
		for key, cases in sorted(groups.items(), key=lambda item: -sum(item[1].values()))[:3]:
			module, name, label = next(iter(cases))
			lines.append(f"{sum(cases.values())} failures ({len(cases)} cases): " + " / ".join(key)[:240])
			lines.append(clean(label)[:70] + " " + rerun(module, name, os.name == "nt")[:170])
	return status, "\n".join(lines)[:1999]


class Run:
	def __init__(self, root):
		self.root = root
		parent = root / "build/audit"
		parent.mkdir(parents=True, exist_ok=True)
		self.log = Path(tempfile.mkdtemp(prefix="gradle-", dir=parent)) / "run.log"

	def execute(self, command, plan):
		before = dict(reports(self.root, plan))
		with self.log.open("ab") as stream:
			code = subprocess.call([*command, "--console=plain"] if "--console=plain" not in command
				else command, cwd=self.root, stdout=stream, stderr=subprocess.STDOUT)
		if code or plan:
			status, message = summarize(self.root, self.log, plan, before, code)
			print(message)
			return status
		return 0
