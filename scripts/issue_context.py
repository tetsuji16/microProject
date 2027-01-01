# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Read local issue paths as data and suggest a verification scope."""
import argparse
import json
from pathlib import Path, PureWindowsPath
import re

if __package__:
	from . import affected
else:
	import affected


def local(raw):
	path = Path(raw.replace("\\", "/"))
	if PureWindowsPath(raw).anchor or ".." in path.parts or ":" in raw:
		raise ValueError("Repository-relative paths only")
	result = (affected.ROOT / path).resolve()
	result.relative_to(affected.ROOT)
	return result


def context(paths, body=""):
	names = set(paths)
	for line in body.splitlines():
		match = re.match(r"^\s*(?:[-*]\s*)?(?:担当パス|回帰例)\s*[:：]\s*(.*)", line)
		if match:
			names.update(re.split(r"[\s,、]+", match[1].replace(chr(96), "").strip()))
		names.update(re.findall(r"(?<![\w./\\:-])(?:modules/[\w./-]+|[\w$]+)\.java\b", line))
	found, unknown = set(), set()
	for name in sorted(names - {""}):
		path = local(name)
		if re.fullmatch(r"[\w$]+\.java", name):
			hits = list((affected.ROOT / "modules").glob("microproject_*/src/**/" + name))
			if len(hits) == 1:
				path = local(hits[0].relative_to(affected.ROOT).as_posix())
		if path.is_file():
			found.add(path.relative_to(affected.ROOT).as_posix())
		else:
			unknown.add(name)
	files = sorted(found)
	selected, reason = affected.select(files)
	owners = sorted({p.split("/")[1][13:] for p in files if p.startswith("modules/microproject_")})
	plan = affected.feature_plan(files)
	contracts = []
	for owner in owners:
		if owner in affected.SPECS:
			spec = affected.SPECS[owner]
			contracts.append(f"{owner}: {affected.CONTRACTS[owner][1]} / 禁止: {spec['forbidden']} / {spec['example']}")
	for prefix, effect, examples, _ in affected.FEATURES.values():
		module, package = prefix.split("/", 1)
		if any(p.startswith("modules/microproject_" + module + "/") and
				"/com/microproject/" + package + "/" in p for p in files):
			contracts.insert(0, effect + " / " + ", ".join(examples))
	if unknown or not files or reason.startswith("unclassified"):
		reason, tasks = "対象未確定", ["test"]
	else:
		tasks = affected.tasks_for(plan or dict.fromkeys(selected, ()))
		if plan:
			reason = "feature and regression filters"
	return dict(modules=owners, contracts=contracts, paths=files, unknown=sorted(unknown),
		reason=reason, command="gradlew " + " ".join(f'"{t}"' if "*" in t else t for t in tasks))


def summary(data):
	lines = ["対象: " + ", ".join(data["modules"]), data["reason"], data["command"],
		*data["contracts"]]
	lines.extend(f"{Path(p).stem}  {p}" for p in data["paths"][:8])
	total = len(lines) + max(0, len(data["paths"]) - 8) + len(data["unknown"])
	output = ""
	for index, line in enumerate(lines):
		if len(output) + len(line) > 1920:
			break
		output += line + "\n"
	else:
		index = len(lines)
	if total > index:
		output += f"残り {total-index} 件（未確定を含む）。詳細は --json\n"
	return output


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("--path", action="append", default=[])
	parser.add_argument("--issue-file")
	parser.add_argument("--json", action="store_true")
	args = parser.parse_args()
	try:
		data = context(args.path, local(args.issue_file).read_text(encoding="utf-8") if args.issue_file else "")
	except (ValueError, OSError) as error:
		parser.error(str(error))
	print(json.dumps(data, ensure_ascii=False) if args.json else summary(data).rstrip())


if __name__ == "__main__":
	main()
