# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
import io
import json
import os
import zipfile
import subprocess
import xml.etree.ElementTree as ET
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts import affected, jdeps_cache


class ImpactTest(unittest.TestCase):
	def test_contracts(self):
		affected.check_contracts()
		with patch.dict(affected.CONTRACTS, {"ui": (set(), "views")}):
			with self.assertRaises(ValueError):
				affected.check_contracts()

	def test_runtime(self):
		self.assertEqual(affected.select(["modules/microproject_exchange/src/main/A.java"])[0],
			{"exchange", "ui"})

	def test_ccpm_consumers(self):
		selected, _ = affected.select(["modules/microproject_ccpm/src/main/java/com/microproject/ccpm/BufferMath.java"])
		self.assertTrue({"ccpm", "core", "ui"} <= selected)
		self.assertNotIn("ribbon", selected)


	def test_gantt_geometry_consumers(self):
		selected, _ = affected.select(["modules/microproject_gantt_geometry/src/main/java/com/microproject/gantt/geometry/MilestoneBounds.java"])
		self.assertTrue({"gantt_geometry", "ui", "ui"} <= selected)
		self.assertNotIn("ribbon", selected)


	def test_task_commands_consumers(self):
		selected, _ = affected.select(["modules/microproject_task_commands/src/main/java/com/microproject/task/commands/PastePreflight.java"])
		self.assertTrue({"task_commands", "ui", "ui"} <= selected)
		self.assertNotIn("ribbon", selected)


	def test_transitive(self):
		self.assertEqual(affected.select(["modules/microproject_core/src/test/A.java"])[0],
			{"core", "exchange", "application", "reports", "ui"})

	def test_unknown(self):
		for path in ["build.gradle.kts", "modules/microproject_new/src/main/X",
				"modules/microproject_ui/src/guiTest/Test.java"]:
			self.assertEqual(affected.select([path])[0], set(affected.CONTRACTS))

	def test_missing_base(self):
		with patch("sys.argv", ["affected.py", "--run"]), patch.object(
				affected, "changes", side_effect=ValueError("missing")), patch.object(
				subprocess, "call", return_value=7) as run:
			self.assertEqual(affected.main(), 7)
			self.assertEqual(run.call_args.args[0][-1], "test")

	def test_worktree(self):
		with tempfile.TemporaryDirectory() as tmp, patch.object(affected, "ROOT", Path(tmp)):
			git = affected.git
			git("init", "-q")
			old = Path(tmp, "old name")
			old.write_text("x")
			git("add", ".")
			git("-c", "user.name=Test", "-c", "user.email=test@example.invalid",
				"commit", "-qm", "base")
			self.assertFalse(affected.changes("HEAD"))
			git("mv", "old name", "new")
			Path(tmp, "untracked").write_text("y")
			self.assertEqual(affected.changes("HEAD"), {"old name", "new", "untracked"})

	def test_examples(self):
		affected.check_examples()
		with patch.object(affected, "ROOT", Path("not-a-repository")):
			with self.assertRaises(ValueError):
				affected.check_examples()

	def test_features(self):
		for owner, _, _, filters in affected.FEATURES.values():
			module, package = owner.split("/", 1)
			path = f"modules/microproject_{module}/src/main/java/com/microproject/{package}/A.java"
			self.assertEqual(affected.feature_plan([path]), {k: set(v) for k, v in filters.items()})

	def test_mixed(self):
		ui = "modules/microproject_ui/src/main/java/com/microproject/ui/view/"
		paths = [ui + "gantt/A.java", ui + "spreadsheet/B.java"]
		tasks = affected.tasks_for(affected.feature_plan(paths))
		self.assertEqual(tasks.count(":microproject_ui:test"), 1)
		self.assertIn("*TaskSheet*", tasks)
		self.assertIn("*.view.gantt.*", tasks)
		paths.append("modules/microproject_core/src/main/java/Shared.java")
		self.assertFalse(affected.feature_plan(paths))
		self.assertIn("exchange", affected.select(paths)[0])

	def test_merge_after_branch_deletion(self):
		pr = dict(number=42, merged_at="today", merge_commit_sha="merged", head=dict(sha="tip", ref="topic"))
		run = dict(id=7, head_branch="topic", head_sha="tip", pull_requests=[], conclusion="success", run_attempt=2)
		data = dict(pr="42", head="tip", base="base", tree="tree", os="Linux", run="7", attempt="2",
			filters={m: [] for m in affected.CONTRACTS}, classes=[["ui", "A"]])
		archive = io.BytesIO()
		with zipfile.ZipFile(archive, "w") as output:
			output.writestr("build/audit/selection.json", json.dumps(data))
		responses = [json.dumps([pr]), json.dumps({"workflow_runs": [run]}),
			json.dumps({"artifacts": [{"id": 1}]}), archive.getvalue()]
		with patch.object(affected, "api", side_effect=responses), patch.object(
				affected, "revision", side_effect=["merged", "base", "tree"]), patch.object(
				affected, "os", environ={"RUNNER_OS": "Linux", "MATRIX_OS": "ubuntu-latest"}):
			self.assertEqual(affected.merged_plan("base")[1], {("ui", "A")})

	def test_pr_evidence(self):
		expected = dict(tree="abc", os="Linux", attempt="2")
		data = dict(expected, filters={m: [] for m in affected.CONTRACTS}, classes=[["ui", "A"]])
		plan, executed = affected.validate_plan(data, expected)
		for key in expected:
			with self.assertRaises(ValueError):
				affected.validate_plan(dict(data, **{key: "old"}), expected)
		with tempfile.TemporaryDirectory() as tmp, patch.object(affected, "ROOT", Path(tmp)):
			root = Path(tmp, "modules/microproject_ui/build/test-results/test")
			root.mkdir(parents=True)
			xml = root / "TEST-a.xml"
			xml.write_text('<testsuite><testcase classname="A"/></testsuite>')
			self.assertEqual(affected.audit(plan, executed), 0)
			self.assertEqual(affected.audit(plan, set()), 1)
			with patch.object(affected, "merged_plan", side_effect=ValueError), patch("builtins.print") as log:
				self.assertEqual(affected.compare("base"), 0)
				log.assert_any_call("No comparison possible.")
				self.assertNotIn("Outside selection", str(log.call_args_list))
			xml.write_text('<testsuite><testcase classname="B"><failure/></testcase></testsuite>')
			self.assertEqual(affected.audit({"ui": ["A"]}, executed), 1)

	def test_audit(self):
		with tempfile.TemporaryDirectory() as tmp, patch.object(affected, "ROOT", Path(tmp)):
			root = Path(tmp, "modules/microproject_ui/build/test-results/test")
			root.mkdir(parents=True)
			self.assertEqual(affected.audit({}), 1)
			(root / "TEST-a.xml").write_text(
				'<testsuite><testcase classname="a.GanttTest" time="1"><failure/></testcase>'
				'<testcase classname="a.Other"><error/></testcase></testsuite>')
			self.assertEqual(affected.audit({"ui": ("*Gantt*",)}), 1)
			self.assertEqual(affected.audit({"ui": ()}), 0)
			self.assertEqual(affected.audit({"core": ()}), 1)

	def sheet_paths(self):
		root = "modules/microproject_ui/src/"
		package = "java/com/microproject/ui/view/spreadsheet/"
		source = root + "main/" + package + "SpreadSheet.java"
		test = root + "test/" + package + "TaskSheetBulkEditRollbackTest.java"
		return [test, source]

	def test_sheet_regression(self):
		plan = affected.feature_plan(self.sheet_paths())
		self.assertEqual(set(plan), {"ui"})
		for example in affected.FEATURES["sheet"][2]:
			self.assertTrue(affected.covered(plan["ui"], "com.microproject.ui.view.spreadsheet." + example))
		self.assertIn(":microproject_ui:test", affected.tasks_for(plan))

	def test_related_regressions(self):
		for module, package, example in [
			("core", "schedule/ccpm", "CriticalChainServiceTest"),
			("ui", "ui/view/gantt", "GanttSelectionGeometrySupportTest"),
		]:
			base = f"modules/microproject_{module}/src/"
			path = f"java/com/microproject/{package}/"
			source = base + "main/" + path + "A.java"
			test = base + "test/" + path + example + ".java"
			self.assertEqual(affected.feature_plan([source, test]), affected.feature_plan([source]))
			with patch.dict(affected.FEATURES, {
				name: (owner, effect, examples, {module: ("*Unrelated*",)})
				for name, (owner, effect, examples, _) in affected.FEATURES.items()
			}):
				self.assertFalse(affected.feature_plan([source, test]))

	def test_wide_scope(self):
		root = "modules/microproject_ui/src/"
		source = root + "main/java/com/microproject/ui/view/gantt/A.java"
		for other in ["test/java/com/microproject/ui/view/gantt/Fixture.java",
				"test/java/com/microproject/ui/view/spreadsheet/GanttTest.java",
				"test/resources/example.xml", "main/java/com/microproject/ui/Shared.java"]:
			self.assertFalse(affected.feature_plan([source, root + other]))
		self.assertFalse(affected.feature_plan([source.replace("/main/", "/test/").replace("A.java", "ATest.java")]))

	@unittest.skipUnless(os.environ.get("RUN_AFFECTED_GRADLE") == "1", "requires Gradle and JDK 25")
	def test_sheet_regression_with_gradle(self):
		with patch.object(affected, "changes", return_value=self.sheet_paths()), patch(
				"sys.argv", ["affected.py", "--ci"]):
			self.assertEqual(affected.main(), 0)
		affected.verify_examples()
		reports = affected.ROOT / "modules/microproject_ui/build/test-results/test"
		executed = set()
		for report in reports.glob("TEST-*.xml"):
			for case in ET.parse(report).iter("testcase"):
				if case.find("skipped") is None:
					executed.add(case.attrib["classname"].split(".")[-1])
		for required in affected.FEATURES["sheet"][2]:
			self.assertIn(required, executed)

	def test_all_module_contracts(self):
		affected.check_contracts()
		with self.assertRaises(ValueError):
			affected.validate_graph({"a": ({"b"}, ""), "b": ({"a"}, "")})
		for name in affected.CONTRACTS:
			changed = {name: ()}
			plan = affected.ci_plan(changed)
			self.assertEqual(plan.keys(), affected.CONTRACTS.keys())
			self.assertFalse(plan[name])
			for module, spec in affected.SPECS.items():
				self.assertTrue(affected.covered(plan[module], spec["example"]))

	def test_ci_fallback(self):
		for paths in [[], ["settings.gradle.kts"], ["scripts/affected.py"]]:
			selected, _ = affected.select(paths)
			self.assertEqual(affected.tasks_for(affected.ci_plan(dict.fromkeys(selected, ()))), ["test"])
		plan = affected.ci_plan(affected.feature_plan(self.sheet_paths()))
		self.assertIn("*TaskSheet*", plan["ui"])
		self.assertIn(affected.SPECS["exchange"]["example"], plan["exchange"])

	def test_execution_evidence(self):
		with tempfile.TemporaryDirectory() as tmp, patch.object(affected, "ROOT", Path(tmp)):
			for module, spec in affected.SPECS.items():
				folder = Path(tmp, "modules", "microproject_" + module, "build/test-results/test")
				folder.mkdir(parents=True)
				report = folder / ("TEST-" + spec["example"] + ".xml")
				cases = [f'<testcase classname="{rule["target"]}" name="{rule["method"]}[1] input"/>'
					for rule in affected.examples(spec)]
				report.write_text("<testsuite>" + "".join(cases) + "</testsuite>")
			affected.verify_examples()
			for bad in ("other()", affected.examples(spec)[0]["method"] + "Extra()"):
				report.write_text(f'<testsuite><testcase classname="{spec["example"]}" name="{bad}"/></testsuite>')
				with self.assertRaises(ValueError):
					affected.verify_examples()
			report.write_text("<testsuite>" + "".join(cases).replace("/>", "><skipped/></testcase>") + "</testsuite>")
			with self.assertRaises(ValueError):
				affected.verify_examples()

	def test_executable_boundaries(self):
		spec = affected.SPECS["contracts"]
		rule = affected.examples(spec)[0]
		for change in ({"id": spec["rules"][0]["id"]}, {"method": "notPresent"}, {"kind": "description"}):
			with patch.dict(rule, change), self.assertRaises(ValueError):
				affected.check_contracts()
		with patch.dict(spec, {"rules": []}), self.assertRaises(ValueError):
			affected.check_contracts()
		original = Path.read_text
		for extra in ('implementation(project(":microproject_ui"))', "remove-limit"):
			def edited(path, **kwargs):
				text = original(path, **kwargs)
				if path.parent.name != "microproject_contracts":
					return text
				return text.replace("java.base", "java.desktop") if extra == "remove-limit" else text + extra
			with patch.object(Path, "read_text", edited), self.assertRaises(ValueError):
				affected.check_contracts()

	def test_package_consumers(self):
		with tempfile.TemporaryDirectory() as tmp, patch.object(affected, "ROOT", Path(tmp)):
			def add(module, kind, path, body):
				path = f"modules/microproject_{module}/src/{kind}/java/com/microproject/{path}.java"
				file = Path(tmp, path)
				file.parent.mkdir(parents=True, exist_ok=True)
				file.write_text(body)
				return path
			source = add("ribbon", "main", "commands/CommandId", "class CommandId {}")
			add("ui", "main", "menu/Action", "class Action { CommandId id; }")
			add("ui", "test", "integration/MenuTest", "class MenuTest { Action action; }")
			add("ui", "test", "other/OtherTest", "class OtherTest {}")
			selected = {"ribbon", "ui"}
			plan = affected.package_plan([source], selected)
			self.assertEqual(plan["ui"], {"com.microproject.integration.*"})
			self.assertFalse(plan["ribbon"])
			self.assertFalse(affected.package_plan([source, "settings.gradle.kts"], selected))
			self.assertFalse(affected.package_plan([source + ".deleted"], selected))

	def test_jdeps_cache(self):
		with tempfile.TemporaryDirectory() as tmp, patch.object(jdeps_cache, "toolchain",
				return_value=("jdeps", "25")) as tool, patch.object(subprocess, "check_output",
				return_value="   com.microproject.ui.OtherTest$Nested -> com.microproject.model.Value core") as call:
			root = Path(tmp)
			modules = {"core", "ui"}
			def populate(worktree):
				for module in modules:
					folder = worktree / f"modules/microproject_{module}/build/classes/java/main"
					folder.mkdir(parents=True)
					(folder / "A.class").write_bytes(b"a")
			populate(root)
			first, reused = jdeps_cache.reports_for(root, modules)
			self.assertEqual((reused, call.call_count), (0, 2))
			call.reset_mock()
			second, reused = jdeps_cache.reports_for(root, modules)
			self.assertEqual((reused, call.call_count), (2, 0))
			paths = ["modules/microproject_core/src/main/java/com/microproject/model/Value.java"]
			for report in (first, second):
				self.assertIn("com.microproject.ui.*", affected.merge_bytecode({"ui": {"*Gantt*"}}, paths, report)["ui"])
			build = root / "modules/microproject_ui/build"
			file = build / "classes/java/main/A.class"
			for edit in (lambda: file.write_bytes(b"b"), lambda: file.rename(file.with_name("B.class")),
					lambda: file.with_name("B.class").unlink(),
					lambda: (build / "audit/jdeps.json").write_text("{}")):
				call.reset_mock()
				edit()
				self.assertEqual(jdeps_cache.reports_for(root, modules)[1], 1)
				self.assertEqual(call.call_count, 1)
			tool.return_value = ("jdeps", "26")
			self.assertEqual(jdeps_cache.reports_for(root, modules)[1], 0)
			other = root / "worktree"
			populate(other)
			self.assertEqual(jdeps_cache.reports_for(other, modules)[1], 0)
			file.write_bytes(b"changed")
			def concurrent_change(*args, **kwargs):
				file.write_bytes(b"new")
				return "stale"
			call.side_effect = concurrent_change
			with patch.object(affected, "ROOT", root):
				self.assertEqual(affected.with_bytecode({"ui": {"*Test"}}, paths, modules, False), {})
			call.side_effect = None
			self.assertEqual(jdeps_cache.reports_for(root, modules)[1], 1)

	def test_compile_failure_not_masked(self):
		with patch.object(subprocess, "call", return_value=7), self.assertRaises(SystemExit) as raised:
			affected.with_bytecode({}, [], {"core"}, True)
		self.assertEqual(raised.exception.code, 7)

	def test_bytecode_widens_only(self):
		paths = ["modules/microproject_core/src/main/java/com/microproject/model/Value.java"]
		report = {"ui": "   com.microproject.view.Editor$Inner -> com.microproject.model.Value core\n"
			"   com.microproject.other.UnexpectedTest -> com.microproject.view.Editor ui\n"}
		source = {"ui": {"*Gantt*"}}
		self.assertEqual(affected.merge_bytecode(source, paths, report)["ui"],
			{"*Gantt*", "com.microproject.other.*"})
		self.assertEqual(affected.merge_bytecode({"ui": ()}, paths, report)["ui"], set())

	@patch.object(affected, "with_bytecode", side_effect=lambda plan, *args: plan)
	def test_ci_command(self, bytecode):
		with patch.object(affected, "changes", return_value=self.sheet_paths()), patch(
				"sys.argv", ["affected.py", "--ci"]), patch.object(subprocess, "call", return_value=0) as run:
			self.assertEqual(affected.main(), 0)
			command = run.call_args.args[0]
			self.assertIn("build", command)
			self.assertIn("installDist", command)
			for module in affected.CONTRACTS:
				self.assertIn(f":microproject_{module}:test", command)
