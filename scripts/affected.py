#!/usr/bin/env python3
# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Select local Gradle unit tests. CI still runs all required checks."""
import argparse
import hashlib
import io
import zipfile
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
SPECS = {file.stem: json.loads(file.read_text(encoding="utf-8"))
	for file in (ROOT / "docs/architecture/contracts").glob("*.json")}
CONTRACTS = {name: (set(spec["dependencies"]), spec["inputs"] + " -> " + spec["outputs"])
	for name, spec in SPECS.items()}


def validate_graph(graph):
	pending = set(graph)
	while pending:
		ready = {name for name in pending if not graph[name][0] & pending}
		if not ready:
			raise ValueError(f"Cyclic dependencies: {sorted(pending)}")
		pending -= ready


def ci_plan(plan):
	"""Run each module's example without narrowing modules scheduled in full."""
	if not plan:
		return dict.fromkeys(CONTRACTS, ())
	result = {}
	for name, spec in SPECS.items():
		if name in plan and not plan[name]:
			result[name] = ()
		else:
			result[name] = set(plan.get(name, ())) | {rule["target"] for rule in examples(spec)}
			if name == "contracts":
				result[name] = ()
	return result


def examples(spec):
	return [rule for rule in spec["rules"] if rule["kind"] == "junit"]


def verify_examples():
	for name, spec in SPECS.items():
		reports = ROOT / f"modules/microproject_{name}/build/test-results/test"
		for rule in examples(spec):
			target, method = rule["target"], rule["method"]
			# Parameterized and dynamic cases must include their factory name and index.
			pattern = re.compile(re.escape(method) + r"(?:\(\)|\[\d+\](?: .*)?)")
			cases = [case for report in reports.glob(f"TEST-{target}*.xml")
				for case in ET.parse(report).iter("testcase")
				if case.get("classname") == target and pattern.fullmatch(case.get("name", ""))]
			if not any(all(case.find(tag) is None for tag in ("skipped", "failure", "error"))
					for case in cases):
				raise ValueError(f"Missing passing example for {name}: {target}.{method}")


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


def package_plan(paths, selected):
	"""Follow Java type names transitively; ambiguous names deliberately widen the plan."""
	changed = set()
	packages = set()
	has_source = False
	for path in paths:
		match = re.fullmatch(r"modules/microproject_(\w+)/src/(main|test)/java/(com/microproject/.+)/(\w+)\.java", path)
		if not match or not (ROOT / path).is_file():
			return {}
		module, kind, package, stem = match.groups()
		if kind == "test" and not stem.endswith("Test"):
			return {}
		if any((module + "/" + package.removeprefix("com/microproject/") + "/").startswith(owner + "/")
				for owner, *_ in FEATURES.values()):
			return {}  # Never override a rejected explicit feature scope.
		has_source |= kind == "main"
		packages.add((module, package))
		changed.add(stem)
	if not has_source:
		return {}

	users = {}
	tests = {}
	for module in selected:
		for kind in ("main", "test"):
			root = ROOT / f"modules/microproject_{module}/src/{kind}/java"
			for source in root.rglob("*.java"):
				package = source.parent.relative_to(root).as_posix()
				if kind == "test" and source.stem.endswith("Test"):
					tests.setdefault(source.stem, set()).add((module, package))
				if (module, package) in packages:
					changed.add(source.stem)
				for token in set(re.findall(r"\b[A-Z]\w*", source.read_text(encoding="utf-8"))):
					users.setdefault(token, set()).add(source.stem)
	queue = list(changed)
	while queue:
		for user in users.get(queue.pop(), ()):
			if user not in changed:
				changed.add(user)
				queue.append(user)
	result = {module: set() for module in selected}
	for name in changed:
		for module, package in tests.get(name, ()):
			result[module].add(package.replace("/", ".") + ".*")
	# A module without direct evidence keeps its complete suite (including indirect consumers).
	# Leave room for the wrapper and system options on Windows.
	if sum(len(item) + 12 for patterns in result.values() for item in patterns) > 4800:
		return {}
	return result


def merge_bytecode(plan, paths, reports, *, reused=None):
	"""Widen source filters with reverse class references, including nested types."""
	users = {}
	owners = {}
	for module, report in reports.items():
		for line in report.splitlines():
			edge = re.match(r"\s+(com\.microproject\.[^\s]+)\s+->\s+(com\.microproject\.[^\s]+)", line)
			if not edge:
				continue
			user, dependency = (value.split("$")[0] for value in edge.groups())
			users.setdefault(dependency, set()).add(user)
			owners[user] = module
	seen = {path.split("/java/", 1)[1][:-5].replace("/", ".") for path in paths
		if "/java/" in path and path.endswith(".java")}
	queue = list(seen)
	while queue:
		for user in users.get(queue.pop(), ()):
			if user not in seen:
				seen.add(user)
				queue.append(user)
	result = {module: set(filters) for module, filters in plan.items()}
	added = 0
	for name in seen:
		if name.endswith("Test") and name in owners:
			module = owners[name]
			if module not in plan or not covered(plan[module], name):
				added += 1
				result.setdefault(module, set()).add(name.rsplit(".", 1)[0] + ".*")
	if reused is not None:
		print(f"jdeps: reused {reused}, analyzed {len(reports) - reused}, added {added} tests")
	if sum(len(pattern) + 12 for patterns in result.values() for pattern in patterns) > 4800:
		return {}
	return result


def with_bytecode(plan, paths, selected, compile_first, run=None):
	if compile_first:
		command = gradle() + [f":microproject_{name}:testClasses" for name in sorted(selected)]
		if run:
			code = run.execute(command, {})
			if code:
				raise SystemExit(code)
		else:
			code = subprocess.call(command, cwd=ROOT)
			if code:
				raise SystemExit(code)
	if __package__:
		from .jdeps_cache import reports_for
	else:
		from jdeps_cache import reports_for
	try:
		reports, reused = reports_for(ROOT, selected)
	except (ValueError, OSError, subprocess.CalledProcessError) as error:
		print(f"jdeps unavailable, using full module tests: {error}", file=sys.stderr)
		return {}
	return merge_bytecode(plan, paths, reports, reused=reused)


def gradle():
	return [".\\gradlew.bat"] if os.name == "nt" else ["bash", "./gradlew"]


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


def revision(ref):
	return git("rev-parse", ref).decode().strip()


def evidence():
	return ROOT / "build/audit/selection.json"


def save_plan(plan, tasks, reason, zone):
	path = evidence()
	path.parent.mkdir(parents=True, exist_ok=True)
	data = dict(base=revision("HEAD^1"), head=revision("HEAD^2"), tree=revision("HEAD^{tree}"),
		pr=os.environ["PR_NUMBER"], os=os.environ["RUNNER_OS"], zone=zone,
		run=os.environ["GITHUB_RUN_ID"], attempt=os.environ["GITHUB_RUN_ATTEMPT"],
		selector=hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
		tasks=tasks, filters={k: sorted(v) for k, v in plan.items()}, reason=reason)
	path.write_text(json.dumps(data), encoding="utf-8")


def results():
	for report in (ROOT / "modules").glob("microproject_*/build/test-results/test/TEST-*.xml"):
		module = report.parents[3].name.removeprefix("microproject_")
		for case in ET.parse(report).iter("testcase"):
			if case.find("skipped") is None:
				yield module, case.get("classname", ""), case


def record_classes():
	data = json.loads(evidence().read_text(encoding="utf-8"))
	data["classes"] = sorted({(m, n) for m, n, _ in results()})
	evidence().write_text(json.dumps(data), encoding="utf-8")


def api(endpoint):
	return subprocess.check_output(["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/{endpoint}"],
		timeout=90)


def merged_plan(before):
	sha = revision("HEAD")
	if revision("HEAD^1") != before:
		raise ValueError("multiple commits")
	pr, = [p for p in json.loads(api(f"commits/{sha}/pulls"))
		if p["merged_at"] and p["merge_commit_sha"] == sha]
	head = pr["head"]["sha"]
	runs = json.loads(api(f"actions/workflows/build.yml/runs?event=pull_request&head_sha={head}"))
	# GitHub clears pull_requests when the source branch disappears. The archived
	# PR number and both commit IDs are still mandatory in validate_plan.
	run = max((r for r in runs["workflow_runs"] if r["head_sha"] == head
		and r["head_branch"] == pr["head"]["ref"]), key=lambda r: r["id"])
	if run["conclusion"] != "success":
		raise ValueError("incomplete build")
	run_id = run["id"]
	name = f"gradle-test-evidence-{run_id}-{run['run_attempt']}-{os.environ['MATRIX_OS']}"
	artifact, = json.loads(api(f"actions/runs/{run_id}/artifacts?name={name}"))["artifacts"]
	with zipfile.ZipFile(io.BytesIO(api(f"actions/artifacts/{artifact['id']}/zip"))) as archive:
		info = archive.getinfo("build/audit/selection.json")
		if info.file_size > 4000000:
			raise ValueError("oversized plan")
		data = json.loads(archive.read(info))
	return validate_plan(data, dict(pr=str(pr["number"]), head=head, base=before,
		tree=revision("HEAD^{tree}"), os=os.environ["RUNNER_OS"], run=str(run_id),
		attempt=str(run["run_attempt"])))


def validate_plan(data, expected):
	if any(data[k] != v for k, v in expected.items()) or not data["classes"]:
		raise ValueError("missing or mismatched PR evidence")
	plan = data["filters"]
	if set(plan) != set(CONTRACTS) or not all(isinstance(v, list) and
			all(isinstance(p, str) for p in v) for v in plan.values()):
		raise ValueError("invalid filters")
	return plan, {(m, n) for m, n in data["classes"]}


def compare(before):
	try:
		plan, executed = merged_plan(before)
	except (OSError, subprocess.SubprocessError, LookupError, ValueError, TypeError, zipfile.BadZipFile):
		print("No comparison possible: no matching PR evidence.")
		plan, executed = None, None
	return audit(plan, executed)


def audit(plan, executed=None):
	failures = missed = total = chosen = 0
	missing = set()
	seconds = selected_seconds = 0.0
	for module, name, case in results():
		included = plan is not None and module in plan and covered(plan[module], name)
		total += 1
		elapsed = float(case.get("time") or 0)
		seconds += elapsed
		if included:
			chosen += 1
			selected_seconds += elapsed
			if executed is not None and (module, name) not in executed:
				missing.add((module, name))
		if case.find("failure") is not None or case.find("error") is not None:
			failures += 1
			if plan is not None and not included:
				missed += 1
				print(f"Outside selection: {module} {name!r}")
	print(f"Full suite failures: {failures}")
	if not total or plan is None:
		print("No comparison possible.")
		return int(not total or bool(failures))
	for module, name in sorted(missing):
		print(f"Selected but not run: {module} {name!r}")
	print(f"Outside selection: {missed}, selected but not run: {len(missing)}")
	print(f"Selected {chosen}/{total} cases, cumulative test time {selected_seconds:.2f}/{seconds:.2f}s")
	return int(bool(missed or missing))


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
	validate_graph(CONTRACTS)
	ids = set()
	for name, directory in modules.items():
		spec = SPECS[name]
		example = directory / "src/test/java" / (spec["example"].replace(".", "/") + ".java")
		if not example.is_file() or not all(spec[key].strip() for key in ("inputs", "outputs", "forbidden")):
			raise ValueError(f"{name}: incomplete contract or missing example")
		source = (directory / "build.gradle.kts").read_text(encoding="utf-8")
		structure = "java.base" if name == "contracts" else directory.name
		if not spec.get("rules") or spec["example"] not in {r["target"] for r in examples(spec)}:
			raise ValueError(f"{name}: missing executable example")
		boundaries = []
		for rule in spec["rules"]:
			if not rule.get("id") or rule["id"] in ids:
				raise ValueError(f"{name}: missing or duplicate rule ID")
			ids.add(rule["id"])
			if rule["kind"] == "verifyArchitectureBoundaries":
				boundaries.append(rule["target"])
			elif rule["kind"] == "junit":
				test = directory / "src/test/java" / (rule["target"].replace(".", "/") + ".java")
				method = re.escape(rule["method"])
				if not test.is_file() or not re.search(r"\b" + method + r"\s*\(", test.read_text(encoding="utf-8")):
					raise ValueError(f"Missing method: {rule['id']}")
			else:
				raise ValueError(f"Unknown check: {rule['kind']}")
		if boundaries != [structure]:
			raise ValueError(f"{name}: missing architecture boundary for {structure}")
		if structure == "java.base" and '"--limit-modules", "java.base"' not in source:
			raise ValueError(f"{name}: missing java.base compiler restriction")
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
	mode.add_argument("--ci", action="store_true", help="Build, install and run selected tests with contracts")
	mode.add_argument("--verify-examples", action="store_true")
	mode.add_argument("--run", action="store_true")
	mode.add_argument("--record-classes", action="store_true")
	mode.add_argument("--full-plan", metavar="ZONE")
	mode.add_argument("--audit", action="store_true", help="Compare committed changes with full CI XML")
	parser.add_argument("--record-plan", action="store_true")
	parser.add_argument("--modules", action="store_true", help="Disable feature narrowing")
	parser.add_argument("--summary", action="store_true", help="Run with compact diagnostics and local logs")
	args = parser.parse_args()
	run = None
	if args.audit:
		return compare(args.base)
	if args.record_classes:
		record_classes()
		return 0
	if args.full_plan:
		save_plan(dict.fromkeys(CONTRACTS, ()), ["build", "installDist"], "explicit full suite", args.full_plan)
		return 0
	if args.summary:
		if args.audit or args.verify_examples:
			parser.error("--summary requires a test run")
		if __package__:
			from .gradle_summary import Run
		else:
			from gradle_summary import Run
		run = Run(ROOT)
		args.run = True
	if args.verify_examples:
		check_contracts()
		verify_examples()
		return 0
	filters = {}
	try:
		check_contracts()
		check_examples()
		paths = changes(args.base, args.audit or args.ci)
		selected, reason = select(sorted(paths))
		if "contracts" in selected and any(path.startswith("modules/microproject_contracts/") for path in paths):
			reason = "shared contracts and all consumers"
		elif not args.modules:
			filters = feature_plan(paths) or package_plan(paths, selected)
			if filters:
				filters = with_bytecode(filters, paths, selected, args.ci or args.run, run)
	except (OSError, ValueError, subprocess.CalledProcessError) as error:
		selected, reason = set(CONTRACTS), f"cannot determine impact: {error}"
	plan = filters or dict.fromkeys(selected, ())
	if not run:
		print("Feature or package selection" if filters else reason)
	if filters and not run:
		for owner, effect, examples, _ in FEATURES.values():
			module, package = owner.split("/", 1)
			if any(f"/{package}/" in path for path in paths):
				print(effect, *examples)
	if args.ci:
		plan = ci_plan(plan)
	if not run:
		for name in sorted(plan):
			print(name, CONTRACTS[name][1])
	if not plan:
		print("No changes. No tests executed.")
		return 0
	tasks = tasks_for(plan)
	if args.ci:
		zone = "Asia/Tokyo" if os.name == "nt" else "UTC"
		tasks = ["build", "installDist", "--console=plain", "-PtestTimeZone=" + zone] + tasks
		if args.record_plan:
			save_plan(plan, tasks, "feature/package" if filters else reason, zone)
	command = gradle() + tasks
	if run:
		return run.execute(command, plan)
	print(" ".join(f'"{arg}"' if "*" in arg else arg for arg in command), flush=True)
	return subprocess.call(command, cwd=ROOT) if args.run or args.ci else 0


if __name__ == "__main__":
	sys.exit(main())
