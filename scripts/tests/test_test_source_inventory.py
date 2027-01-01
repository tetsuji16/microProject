import json
import subprocess
import tempfile
import unittest
from pathlib import Path

import sys

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "scripts"))

import test_source_inventory as inventory


class TestSourceInventoryTest(unittest.TestCase):
	def test_records_contracts_and_separates_smoke_from_full(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			gui = root / "modules/ui/src/guiTest/java/p"
			gui.mkdir(parents=True)
			(gui / "EditorTest.java").write_text("""
				class EditorTest {
					@Test @GuiJourney(InputMechanism.KEY) void commitsOnEnter() {}
					@ParameterizedTest @ValueSource(strings = {"x"}) void rejectsInvalid(String s) {}
				}
			""", encoding="utf-8")
			(gui / "GuiRunReport.java").write_text("class GuiRunReport {}", encoding="utf-8")
			test, report = inventory.test_sources(root)
			self.assertEqual(["commitsOnEnter", "rejectsInvalid"], [c["method"] for c in test["contracts"]])
			self.assertEqual([["full", "smoke"], ["full"]], [c["gates"] for c in test["contracts"]])
			self.assertEqual("diagnostic", report["classification"])

	def test_cli_links_contracts_to_original_method_name_lines(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			source = root / "modules/core/src/test/java/example/Lines.java"
			source.parent.mkdir(parents=True)
			(root / "TEST_PLAN.md").write_text("", encoding="utf-8")
			lines = [
				"/* header", " * @Test void notATest() {}", " */",
				"class Lines {", "    // @Test void notATestEither() {}",
				'    String sample = """', "        @Test void ignored() {}", '        """;',
				"    @Test void first() {}", "    @Test", "    void", "    second() {}", "}",
			]
			for separator in ("\n", "\r\n"):
				with self.subTest(separator=repr(separator)):
					source.write_bytes(separator.join(lines).encode("utf-8"))
					run = subprocess.run(
						[sys.executable, str(REPO_ROOT / "scripts/test_source_inventory.py"),
						 "--repo", str(root), "--check"], capture_output=True, text=True, check=True,
					)
					cases = json.loads(run.stdout)["sources"][0]["contracts"]
					self.assertEqual([("first", 9), ("second", 12)],
					                 [(c["method"], c["line"]) for c in cases])

	def test_flags_ambiguous_method_ids_and_inventories_resources(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			base = root / "modules/core/src/test"
			(base / "java").mkdir(parents=True)
			(base / "resources").mkdir()
			(base / "resources/old.mpo").write_bytes(b"fixture")
			(base / "java/Example.java").write_text(
				"class Example { @Test void check() {} @Test void check(TestInfo info) {} }",
				encoding="utf-8",
			)
			(root / "TEST_PLAN.md").write_text("", encoding="utf-8")
			result = inventory.build_inventory(root)
			self.assertEqual(["modules/core/src/test/java/Example.java"], result["missing_or_ambiguous_contracts"])
			self.assertEqual("modules/core/src/test/resources/old.mpo", result["resources"][0]["path"])

	def test_classifies_test_and_support_files_by_source_set(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			unit = root / "modules" / "core" / "src" / "test" / "java" / "p" / "DomainTest.java"
			gui = root / "modules" / "ui" / "src" / "guiTest" / "java" / "p" / "Journey.java"
			unit.parent.mkdir(parents=True)
			gui.parent.mkdir(parents=True)
			unit.write_text("package p; class DomainTest { @Test void invariant() {} }", encoding="utf-8")
			gui.write_text("package p; class Journey { void helper() {} }", encoding="utf-8")

			rows = inventory.test_sources(root)

			self.assertEqual(
				[(row["source_set"], row["classification"]) for row in rows],
				[("test", "test"), ("guiTest", "support")],
			)

	def test_counts_qualified_jupiter_annotations_but_not_lookalikes(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			source = root / "modules" / "core" / "src" / "test" / "java"
			source.mkdir(parents=True)
			(source / "Qualified.java").write_text(
				"package p; class Qualified { "
				"@org.junit.jupiter.params.ParameterizedTest void samples() {} "
				"@org.junit.jupiter.api.Test void single() {} "
				"// @org.junit.jupiter.api.TestFactory\n"
				"}",
				encoding="utf-8",
			)
			(source / "Utility.java").write_text(
				"package p; class Utility { @other.Test void custom() {} }",
				encoding="utf-8",
			)
			self.assertEqual(
				[(row["classification"], row["junit_annotations"]) for row in inventory.test_sources(root)],
				[("test", 2), ("support", 0)],
			)

	def test_cli_inventories_jqwik_methods_not_generated_inputs_or_lookalikes(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			source = root / "modules/contracts/src/test/java/p"
			source.mkdir(parents=True)
			(root / "TEST_PLAN.md").write_text("", encoding="utf-8")
			(source / "Properties.java").write_text(
				"import net.jqwik.api.Property;\nclass Properties {\n"
				'  @Property(tries = 300, seed = "4145")\n'
				"  void moving(@ForAll int x, @ForAll String text) {}\n"
				"  @net.jqwik.api.Example void example() {}\n"
				"  @Test @Property void shared() {}\n"
				"  @Test void ordinary() {}\n"
				"  @Example void unrelated() {}\n"
				"  // @net.jqwik.api.Property void commentedOut() {}\n"
				'}', encoding="utf-8")
			(source / "Wildcard.java").write_text(
				"import net.jqwik.api.*; import example.Property; class Wildcard {"
				" @Example void known() {} @Property void unrelated() {} }", encoding="utf-8")
			(source / "Helper.java").write_text(
				'/* import net.jqwik.api.*; */ class Helper { @Property void helper() {}'
				' @other.Example void more() {} String s = "@net.jqwik.api.Property"; }', encoding="utf-8")
			run = subprocess.run([sys.executable, str(REPO_ROOT / "scripts/test_source_inventory.py"),
			                      "--repo", str(root), "--check"], capture_output=True, text=True, check=True)
			helper, row, wildcard = json.loads(run.stdout)["sources"]
			self.assertEqual(("test", 2, 3), (row["classification"], row["junit_annotations"], row["jqwik_annotations"]))
			self.assertEqual([("moving", 4), ("example", 5), ("shared", 6), ("ordinary", 7)],
			                 [(c["method"], c["line"]) for c in row["contracts"]])
			self.assertTrue(all(c["gates"] == ["test"] for c in row["contracts"]))
			self.assertEqual(["known"], [c["method"] for c in wildcard["contracts"]])
			self.assertEqual("support", helper["classification"])

	def test_check_rejects_duplicate_names_across_static_and_qualified_factory_calls(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			source = root / "modules/core/src/test/java/p"
			source.mkdir(parents=True)
			(root / "TEST_PLAN.md").write_text("# Test plan", encoding="utf-8")
			def write(name, imports, call):
				(source / f"{name}.java").write_text(
					f"package p; {imports} class {name} {{ Object sample() {{ return {call}; }} }}",
					encoding="utf-8",
				)
			def check():
				dest = root / "inventory.json"
				run = subprocess.run(
					[sys.executable, str(REPO_ROOT / "scripts/test_source_inventory.py"),
					 "--repo", str(root), "--check", "--output", str(dest)], check=False,
				)
				return run.returncode, json.loads(dest.read_text(encoding="utf-8"))

			imports = "import static org.junit.jupiter.api.DynamicTest."
			write("Qualified", "import org.junit.jupiter.api.DynamicTest;", 'DynamicTest.dynamicTest("same", () -> {})')
			write("Explicit", imports + "dynamicTest;", 'dynamicTest("same", () -> {})')
			write("Wildcard", imports + "*;", 'dynamicTest("same", () -> {})')
			write("Other", imports + "dynamicTest;", 'other(factory). /* not JUnit */ dynamicTest("same", () -> {})')
			write("Lookalike", "", 'CustomDynamicTest.dynamicTest("same", () -> {})')
			write("NoImport", "/* " + imports + "dynamicTest; */", 'dynamicTest("same", () -> {})')

			code, result = check()
			expected = [f"modules/core/src/test/java/p/{name}.java" for name in ("Explicit", "Qualified", "Wildcard")]
			self.assertEqual(result["duplicate_static_dynamic_test_names"], {"same": expected})
			self.assertEqual(result["unresolved_dynamic_test_name_expressions"], [])
			self.assertEqual(code, 1)

			for name in ("Explicit", "Wildcard"):
				write(name, imports + "dynamicTest;", f'dynamicTest("{name}", () -> {{}})')
			code, result = check()
			self.assertEqual(result["duplicate_static_dynamic_test_names"], {})
			self.assertEqual(code, 0)

	def test_finds_missing_paths_and_duplicate_numbered_dynamic_names(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			for name in ("FirstTest", "SecondTest"):
				path = root / "modules" / "core" / "src" / "test" / "java" / "p" / f"{name}.java"
				path.parent.mkdir(parents=True, exist_ok=True)
				path.write_text(
					'package p; class ' + name + ' { '
					'@TestFactory Stream<DynamicTest> cases() { '
					'DynamicTest.dynamicTest(id("CASE", 2), () -> {}); } '
					'private static String id(String group, int number) { return "SUITE-" + group; } }',
					encoding="utf-8",
				)
			commented = root / "modules" / "core" / "src" / "test" / "java" / "p" / "Commented.java"
			commented.write_text(
				'package p; class Commented { '
				'// @Test DynamicTest.dynamicTest("duplicate-id", () -> {});\n'
				'String sample = "DynamicTest.dynamicTest(\\\"duplicate-id\\\", () -> {})"; '
				+ 'String documentation = """\n'
				+ '@TestFactory class Fake { DynamicTest.dynamicTest("fake-textblock", () -> {});\n'
				+ '\\""" escaped delimiter remains inside this text block\n'
				+ 'class AlsoFake {}\n"""; '
				+ '@TestFactory Stream<DynamicTest> actual() { '
				+ 'return Stream.of(DynamicTest.dynamicTest("real-id", () -> {})); } }',
				encoding="utf-8",
			)
			(root / "TEST_PLAN.md").write_text("Fixture `fixtures/missing.mpp`", encoding="utf-8")

			self.assertEqual(inventory.missing_documented_paths(root), ["fixtures/missing.mpp"])
			self.assertEqual(
				inventory.dynamic_id_audit(root)[0],
				{"SUITE-CASE-02": [
					"modules/core/src/test/java/p/FirstTest.java",
					"modules/core/src/test/java/p/SecondTest.java",
				]},
			)
			self.assertEqual(
				inventory.dynamic_id_audit(root)[1],
				[],
			)
			commented_rows = [
				row for row in inventory.test_sources(root)
				if row["path"].endswith("Commented.java")
			]
			self.assertEqual(commented_rows[0]["class_names"], ["Commented"])
			self.assertEqual(commented_rows[0]["junit_annotations"], 1)


if __name__ == "__main__":
	unittest.main()
