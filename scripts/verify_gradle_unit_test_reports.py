#!/usr/bin/env python3
# MIT License
#
# Copyright (c) 2026 microProject
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to deal
# in the Software without restriction, including without limitation the rights
# to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
# copies of the Software, and to permit persons to whom the Software is
# furnished to do so, subject to the following conditions:
#
# The above copyright notice and this permission notice shall be included in all
# copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.
"""Require nonempty passing Gradle unit-test evidence for each Java test module."""

import argparse
from dataclasses import dataclass
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


@dataclass
class Result:
	passed: int = 0
	skipped: int = 0
	failures: int = 0
	errors: int = 0


def read_report(path: Path, factories: set[str] | None = None) -> Result:
	suite = ET.parse(path).getroot()
	if suite.tag != "testsuite":
		raise ValueError("expected a Gradle testsuite root")

	result = Result()
	statuses = {"skipped": "skipped", "failure": "failures", "error": "errors"}
	cases = suite.findall("testcase")
	seen = set()
	for case in cases:
		# Gradle flattens factory children into their class suite. Check the
		# rendered labels, including computed IDs that a source scan cannot resolve.
		class_name = case.get("classname", "")
		if factories and class_name in factories:
			key = (class_name, case.get("name"))
			if key in seen:
				raise ValueError(f"duplicate dynamic test name in {class_name}: {key[1]}")
			seen.add(key)
		outcomes = [statuses[child.tag] for child in case if child.tag in statuses]
		if len(outcomes) > 1:
			raise ValueError("testcase has multiple outcomes")
		field = outcomes[0] if outcomes else "passed"
		setattr(result, field, getattr(result, field) + 1)

	for field, count in (
		("tests", len(cases)),
		("skipped", result.skipped),
		("failures", result.failures),
		("errors", result.errors),
	):
		if suite.get(field) != str(count):
			raise ValueError(f"{field} does not match testcase results (expected {count})")
	return result


def check_reports(directory: Path, label: str, kind: str, sources: Path | None = None) -> int:
	failed = False
	reports = sorted(directory.glob("TEST-*.xml"))
	if not reports:
		print(f"{label}: no Gradle {kind} XML reports", file=sys.stderr)
		return 1

	factories = set()
	if sources:
		for source in sources.rglob("*.java"):
			if b"@TestFactory" in source.read_bytes():
				factories.add(".".join(source.relative_to(sources).with_suffix("").parts))
	results = []
	for report in reports:
		try:
			results.append(read_report(report, factories))
		except (ET.ParseError, OSError, ValueError) as exc:
			print(f"{label}/{report.name}: {exc}", file=sys.stderr)
			failed = True
	if failed:
		return 1

	passed = sum(result.passed for result in results)
	skipped = sum(result.skipped for result in results)
	failures = sum(result.failures for result in results)
	errors = sum(result.errors for result in results)
	print(f"{label}: passed={passed}, skipped={skipped}, failures={failures}, errors={errors}")
	if not passed or failures or errors:
		print(f"{label}: insufficient passing {kind} evidence", file=sys.stderr)
		failed = True

	return int(failed)


def main() -> int:
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
	parser.add_argument("--gui-reports", type=Path,
		help="Validate one GUI leg's Gradle XML directory (the runner still owns skip-reason policy)")
	args = parser.parse_args()
	if args.gui_reports is not None:
		return check_reports(args.gui_reports, "GUI gate", "GUI-test")
	modules = sorted(
		module for module in (args.root / "modules").glob("*")
		if any(source.is_file() for source in (module / "src/test/java").rglob("*.java"))
	)
	if not modules:
		print("No modules with Java unit-test sources found", file=sys.stderr)
		return 1

	return int(any([
		check_reports(module / "build/test-results/test", module.name, "unit-test", module / "src/test/java")
		for module in modules
	]))


if __name__ == "__main__":
	sys.exit(main())
