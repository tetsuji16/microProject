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


def changes(base):
	start = git("merge-base", base, "HEAD").strip().decode("ascii")
	raw = git("diff", "--no-renames", "--name-only", "-z", start, "--")
	raw += git("ls-files", "--others", "--exclude-standard", "-z")
	return {os.fsdecode(p) for p in raw.split(b"\0") if p}


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("--base", default="origin/master")
	parser.add_argument("--run", action="store_true")
	args = parser.parse_args()
	try:
		check_contracts()
		selected, reason = select(changes(args.base))
	except (OSError, ValueError, subprocess.CalledProcessError) as error:
		selected, reason = set(CONTRACTS), f"cannot determine impact: {error}"
	print(reason)
	for name in sorted(selected):
		print(name, CONTRACTS[name][1])
	if not selected:
		print("No changes. No tests executed.")
		return 0
	tasks = ["test"] if selected == CONTRACTS.keys() else [
		f":microproject_{name}:test" for name in sorted(selected)]
	command = ([".\\gradlew.bat"] if os.name == "nt" else ["bash", "./gradlew"]) + tasks
	print(" ".join(command), flush=True)
	return subprocess.call(command, cwd=ROOT) if args.run else 0


if __name__ == "__main__":
	sys.exit(main())
