# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Summarize PIT results only for explicitly selected contract classes."""
from collections import Counter
import json
from pathlib import Path
import xml.etree.ElementTree as ET


def summarize(folder, targets):
	if not targets:
		raise ValueError("No mutation targets")
	root = ET.parse(folder / "mutations.xml").getroot()
	rows = []
	counts = Counter()
	for node in root.findall("mutation"):
		status = node.attrib["status"]
		owner = node.findtext("mutatedClass")
		if owner not in targets:
			raise ValueError(f"Unexpected class: {owner}")
		row = {key: node.findtext(key) for key in ("mutatedClass", "mutatedMethod", "lineNumber", "mutator")}
		if not all(row.values()) or not status:
			raise ValueError("Incomplete PIT mutation")
		rows.append(dict(row, status=status, description=node.findtext("description")))
		counts[status] += 1
	if targets != {row["mutatedClass"] for row in rows}:
		raise ValueError("No mutations for one or more contract targets")
	(folder / "details.json").write_text(json.dumps(rows, indent=2), encoding="utf-8")
	errors = sum(n for status, n in counts.items()
		if status not in {"KILLED", "SURVIVED", "NO_COVERAGE", "TIMED_OUT"})
	lines = ["### PIT — selected contract classes only",
		f"Generated {len(rows)}, killed {counts['KILLED']}, survived {counts['SURVIVED']}, "
		f"uncovered {counts['NO_COVERAGE']}, timed out {counts['TIMED_OUT']}, execution errors {errors}"]
	for row in rows:
		if row["status"] != "KILLED" and len(lines) < 9:
			lines.append(f"- {row['status']} {row['mutatedClass']}.{row['mutatedMethod']}:"
				f"{row['lineNumber']} {row['mutator'].split('.')[-1]}")
	lines.append("All locations and outcomes are in reports/pit/details.json.")
	summary = "\n".join(lines) + "\n"
	(folder / "summary.md").write_text(summary, encoding="utf-8")
	return summary, errors


if __name__ == "__main__":
	module = Path(__file__).resolve().parents[1] / "modules/microproject_contracts"
	rows = (module / "mutations.tsv").read_text(encoding="utf-8").splitlines()
	targets = {line.split("\t")[0] for line in rows if line and not line.startswith("#") and line.split("\t")[1] != "-"}
	summary, errors = summarize(module / "build/reports/pit", targets)
	print(summary, end="")
	raise SystemExit(int(bool(errors)))
