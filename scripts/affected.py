#!/usr/bin/env python3
# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Select local Gradle unit tests. CI still runs all required checks."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
# Module -> direct dependencies (including runtime/test), owned input -> output/effect.
CONTRACTS = {
	"contrib": (set(), "Library arguments -> bundled library results"),
	"core": ({"contrib"}, "Tasks, resources and calendars -> model changes and schedules"),
	"application": ({"core"}, "File requests and policy -> open/save decisions and workflow results"),
	"exchange": ({"core", "contrib"}, "Files <-> project data (POD import only)"),
	"reports": ({"core", "contrib"}, "Project data and report settings -> rendered reports"),
	"ribbon": (set(), "Command IDs and layout definitions -> ribbon model"),
	"ui": ({"application", "contrib", "core", "exchange", "reports", "ribbon"},
		"User events and document state -> commands, notifications and Swing views"),
}


# Owned package, observable contract, required examples and related Gradle filters.
# Consumers outside the owning package belong here too.
FEATURES = {
	"ccpm": (
		"core/schedule/ccpm",
		"Tasks and constraints -> chain, rendered buffers and persisted values",
		("CriticalChainServiceTest", "GanttCcpmBufferTest", "CcpmExistingFileRoundTripTest"),
		{"core": ("*.schedule.ccpm.*",), "ui": ("*Ccpm*", "*CriticalChain*"),
		 "exchange": ("*Ccpm*",)}),
	"gantt": (
		"ui/ui/view/gantt",
		"Task and selection geometry -> visible links and buffer positions",
		("GanttSelectionGeometrySupportTest", "GanttCcpmBufferTest"),
		{"ui": ("*.view.gantt.*", "*Gantt*", "*CriticalChain*")}),
	"sheet": (
		"ui/ui/view/spreadsheet",
		"Projected rows and bulk edits -> stable selection, atomic rollback on refusal",
		("SpreadSheetProjectionSelectionTest", "TaskSheetBulkEditRollbackTest"),
		{"ui": ("*.view.spreadsheet.*", "*TaskTable*", "*TaskSheet*", "*SpreadSheet*",
			"*Selection*", "*Paste*", "*Gantt*")}),
}


def feature_plan(paths):
	names = set()
	regressions = []
	for path in paths:
		match = re.fullmatch(r"modules/microproject_(\w+)/src/(main|test)/java/com/microproject/(.+)\.java", path)
		if not match:
			return {}
		module, kind, relative = match.groups()
		for name, (owner, _, _, _) in FEATURES.items():
			if not f"{module}/{relative}".startswith(owner + "/"):
				continue
			if kind == "main":
				names.add(name)
			elif relative.endswith("Test"):
				regressions.append((name, module, "com.microproject." + relative.replace("/", ".")))
			else:
				return {}
			break
		else:
			return {}
	# Tests must never create a feature scope or silently fall outside its filters.
	for name, module, classname in regressions:
		patterns = FEATURES[name][3].get(module)
		if name not in names or not patterns or not covered(patterns, classname):
			return {}
	filters = {}
	for name in sorted(names):
		for module, patterns in FEATURES[name][3].items():
			filters.setdefault(module, set()).update(patterns)
	return filters


def covered(patterns, classname):
	return not patterns or any(re.fullmatch(re.escape(p).replace(r"\*", ".*"), classname)
		for p in patterns)


def check_examples():
	for owner, _, examples, filters in FEATURES.values():
		missing = set(examples)
		for module, patterns in filters.items():
			root = ROOT / f"modules/microproject_{module}/src/test/java"
			for source in root.rglob("*Test.java"):
				if source.stem in missing and covered(patterns,
						".".join(source.relative_to(root).with_suffix("").parts)):
					missing.remove(source.stem)
		if missing:
			raise ValueError(f"{owner}: missing contract tests {sorted(missing)}")


def audit(plan):
	reports = failures = missed = total = chosen = 0
	seconds = selected_seconds = 0.0
	for report in (ROOT / "modules").glob("microproject_*/build/test-results/test/TEST-*.xml"):
		module = report.parents[3].name.removeprefix("microproject_")
		reports += 1
		for case in ET.parse(report).iter("testcase"):
			name = case.get("classname", "")
			included = module in plan and covered(plan[module], name)
			total += 1
			elapsed = float(case.get("time") or 0)
			seconds += elapsed
			if included:
				chosen += 1
				selected_seconds += elapsed
			if case.find("failure") is None and case.find("error") is None:
				continue
			failures += 1
			if not included:
				missed += 1
				print(f"Outside selection: {module} {name!r}")
	print(f"XML reports: {reports}, failures: {failures}, outside selection: {missed}")
	print(f"Selected {chosen}/{total} cases, cumulative test time {selected_seconds:.2f}/{seconds:.2f}s")
	if not reports:
		print("No comparison possible. Check the Gradle build.")
	return int(bool(missed or not reports))


def tasks_for(plan):
	if plan == dict.fromkeys(CONTRACTS, ()):
		return ["test"]
	tasks = []
	for name, patterns in sorted(plan.items()):
		tasks.append(f":microproject_{name}:test")
		for pattern in sorted(patterns):
			tasks.extend(["--tests", pattern])
	return tasks


def check_contracts():
	modules = {p.name.removeprefix("microproject_"): p for p in
		(ROOT / "modules").glob("microproject_*") if p.is_dir()}
	if modules.keys() != CONTRACTS.keys():
		raise ValueError("Update CONTRACTS for the current modules")
	for name, directory in modules.items():
		source = (directory / "build.gradle.kts").read_text(encoding="utf-8")
		actual = set(re.findall(r'":microproject_(\w+)"', source))
		expected, effect = CONTRACTS[name]
		if actual != expected or not actual <= modules.keys() or not effect:
			raise ValueError(f"{name}: check CONTRACTS against Gradle: {sorted(actual)}")


def select(paths):
	selected = set()
	for path in paths:
		match = re.fullmatch(r"modules/microproject_(\w+)/src/(main|test)/.+", path, re.S)
		if not match or match[1] not in CONTRACTS:
			return set(CONTRACTS), f"unclassified: {path!r}"
		selected.add(match[1])
	# Test support is shared too. Follow reverse edges until stable.
	while True:
		expanded = selected | {m for m, (deps, _) in CONTRACTS.items() if deps & selected}
		if expanded == selected:
			return selected, "changed modules and consumers"
		selected = expanded


def git(*args):
	return subprocess.check_output(["git", *args], cwd=ROOT)


def changes(base, committed=False):
	start = git("merge-base", base, "HEAD").strip().decode("ascii")
	end = ["HEAD"] if committed else []
	raw = git("diff", "--no-renames", "--name-only", "-z", start, *end, "--")
	if not committed:
		raw += git("ls-files", "--others", "--exclude-standard", "-z")
	return {os.fsdecode(p) for p in raw.split(b"\0") if p}


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("--base", default="origin/master")
	mode = parser.add_mutually_exclusive_group()
	mode.add_argument("--run", action="store_true")
	mode.add_argument("--audit", action="store_true", help="Compare committed changes with full CI XML")
	parser.add_argument("--modules", action="store_true", help="Disable feature narrowing")
	args = parser.parse_args()
	filters = {}
	try:
		check_contracts()
		check_examples()
		paths = changes(args.base, args.audit)
		selected, reason = select(sorted(paths))
		if not args.modules:
			filters = feature_plan(paths)
	except (OSError, ValueError, subprocess.CalledProcessError) as error:
		selected, reason = set(CONTRACTS), f"cannot determine impact: {error}"
	plan = filters or dict.fromkeys(selected, ())
	print("Feature contracts" if filters else reason)
	if filters:
		for owner, effect, examples, _ in FEATURES.values():
			module, package = owner.split("/", 1)
			if any(f"/{package}/" in path for path in paths):
				print(effect, *examples)
	if args.audit:
		return audit(plan)
	for name in sorted(plan):
		print(name, CONTRACTS[name][1])
	if not selected:
		print("No changes. No tests executed.")
		return 0
	tasks = tasks_for(plan)
	command = ([".\\gradlew.bat"] if os.name == "nt" else ["bash", "./gradlew"]) + tasks
	print(" ".join(f'"{arg}"' if "*" in arg else arg for arg in command), flush=True)
	return subprocess.call(command, cwd=ROOT) if args.run else 0


if __name__ == "__main__":
	sys.exit(main())
