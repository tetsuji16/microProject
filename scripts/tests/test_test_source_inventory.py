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

	def test_counts_jqwik_properties_but_not_lookalikes(self):
		cases = {
			"Imported": ("import net.jqwik.api.ForAll; import net.jqwik.api.Property; class Imported {\n"
				"// @Property void comment() {}\n"
				"@Property(tries = 300, seed = \"4145\")\nvoid holds(@ForAll int x, @ForAll(\"texts\") String s) {}\n"
				"@org.junit.jupiter.api.Test void single() {} }", [("holds", 4), ("single", 5)]),
			"Wildcard": ("import net.jqwik.api.*; class Wildcard { @Example void example() {} }", [("example", 1)]),
			"Qualified": ("class Qualified { @net.jqwik.api.Property boolean named() { return true; } }", [("named", 1)]),
			"Unimported": ("class Unimported { @Property void custom() {} @other.Example void other() {} }", []),
			"OtherImport": ("import net.jqwik.api.*; import other.Property; class OtherImport { @Property void custom() {} }", []),
			"Declared": ("import net.jqwik.api.*; class Declared { @interface Property {} @Property void custom() {} }", []),
			"Arguments": ("import net.jqwik.api.*; class Arguments { @Provide int values(@ForAll int x) { return x; } }", []),
			"Commented": ("/* import net.jqwik.api.Property; */ class Commented { @Property void custom() {} }", []),
		}
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			source = root / "modules/contracts/src/test/java"
			source.mkdir(parents=True)
			(root / "TEST_PLAN.md").write_text("", encoding="utf-8")
			for name, (text, _) in cases.items():
				(source / f"{name}.java").write_text(text, encoding="utf-8")
			report = inventory.build_inventory(root)
			rows = {Path(row["path"]).stem: row for row in report["sources"]}
			for name, (_, expected) in cases.items():
				with self.subTest(name):
					row = rows[name]
					self.assertEqual("test" if expected else "support", row["classification"])
					self.assertEqual("contracts", row["module"])
					self.assertEqual(expected, [(c["method"], c["line"]) for c in row["contracts"]])
					self.assertTrue(all(c["gates"] == ["test"] for c in row["contracts"]))
			self.assertEqual([], report["missing_or_ambiguous_contracts"])

	def test_jqwik_wildcard_respects_package_annotation_types(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			files = {
				"core/src/test/java/p/Local.java": "package p; @interface Property {}",
				"core/src/test/java/p/Wild.java": "package p; import net.jqwik.api.*; class Wild { @Property void custom() {} @Example void real() {} }",
				"core/src/test/java/p/Explicit.java": "package p; import net.jqwik.api.Property; class Explicit { @Property void real() {} }",
				"core/src/test/java/p/Qualified.java": "package p; class Qualified { @net.jqwik.api.Property void real() {} }",
				"core/src/test/java/q/Other.java": "package q; import net.jqwik.api.*; class Other { @Property void real() {} }",
				"core/src/main/java/q/Nested.java": "package q; class Nested { @interface Property {} } // @interface Example {}",
				"core/src/main/java/r/Custom.java": "package r; public @ /* comment */ interface Example {}",
				"core/src/test/java/r/MainShadow.java": "package r; import net.jqwik.api.*; class MainShadow { @Example void custom() {} }",
				"core/src/guiTest/java/p/GuiShadow.java": "package p; import net.jqwik.api.*; class GuiShadow { @Property void custom() {} }",
				"core/src/guiTest/java/q/GuiOnly.java": "package q; @interface Property {}",
				"other/src/test/java/p/SeparateModule.java": "package p; import net.jqwik.api.*; class SeparateModule { @Property void real() {} }",
			}
			for relative, content in files.items():
				path = root / "modules" / relative
				path.parent.mkdir(parents=True, exist_ok=True)
				path.write_text(content, encoding="utf-8")
			rows = {Path(row["path"]).stem: row for row in inventory.test_sources(root)}
			for name, expected in {"Wild": ["real"], "Explicit": ["real"], "Qualified": ["real"],
					"Other": ["real"], "MainShadow": [], "GuiShadow": [], "SeparateModule": ["real"]}.items():
				with self.subTest(name=name):
					self.assertEqual(expected, [c["method"] for c in rows[name]["contracts"]])
					self.assertEqual(len(expected), rows[name]["junit_annotations"])
					self.assertEqual("test" if expected else "support", rows[name]["classification"])

	def test_jqwik_nested_annotation_shadows_only_its_enclosing_type(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			source = root / "modules/core/src/test/java/p"
			source.mkdir(parents=True)
			(source / "Scopes.java").write_text(
				"package p; import net.jqwik.api.Property; "
				"class Real { @Property void real() {} } "
				"class Other { @interface Property {} @Property void custom() {} "
				"class Inner { @Property void inheritedCustom() {} "
				"@net.jqwik.api.Property void explicitQualified() {} } } "
				"class Later { @Property void later() {} }", encoding="utf-8")
			row = inventory.test_sources(root)[0]
			self.assertEqual(["real", "explicitQualified", "later"], [c["method"] for c in row["contracts"]])
			self.assertEqual(3, row["junit_annotations"])

	def test_jqwik_inherited_annotation_requires_unambiguous_qualification(self):
		with tempfile.TemporaryDirectory() as temporary:
			root = Path(temporary)
			source = root / "modules/core/src/test/java/p"
			source.mkdir(parents=True)
			(root / "TEST_PLAN.md").write_text("", encoding="utf-8")
			path = source / "Inheritance.java"
			fixture = """package p;
import net.jqwik.api.Property;
class Parent { @interface Property {} }
class Child extends Parent { @Property void custom() {} }
class Real { @Property void real() {} }
class Genuine extends Base { @Property void uncertain() {} }
class Nested extends Base { class Inside { @Property void uncertainNested() {} } }
class Qualified extends Base { @net.jqwik.api.Property void explicit() {} }
"""
			path.write_text(fixture, encoding="utf-8")
			report = inventory.build_inventory(root)
			row = report["sources"][0]
			self.assertEqual(["real", "explicit"], [c["method"] for c in row["contracts"]])
			self.assertEqual([{"line": line, "annotation": "Property"} for line in (4, 6, 7)], row["jqwik_ambiguities"])
			self.assertEqual([row["path"]], report["missing_or_ambiguous_contracts"])
			command = [sys.executable, str(REPO_ROOT / "scripts/test_source_inventory.py"), "--repo", str(root), "--check"]
			self.assertEqual(1, subprocess.run(command, capture_output=True).returncode)
			path.write_text(fixture.replace("@Property void custom", "@Parent.Property void custom")
				.replace("@Property void uncertain", "@net.jqwik.api.Property void uncertain"), encoding="utf-8")
			self.assertEqual(0, subprocess.run(command, capture_output=True).returncode)

	def test_ribbon_selector_count_stays_jupiter_only(self):
		self.assertEqual([], inventory.TEST_ANNOTATION.findall(
			"import net.jqwik.api.*; @Property void a() {} @net.jqwik.api.Example void b() {}"))

	def test_repository_jqwik_property_is_an_executed_contract(self):
		row = next(row for row in inventory.test_sources(REPO_ROOT)
			if row["path"].endswith("/com/microproject/contracts/ValuePropertyTest.java"))
		self.assertEqual(("microproject_contracts", "test"), (row["module"], row["classification"]))
		method = "movingPreservesSizeAndCommutesWithFormatting"
		self.assertEqual([(method, ["test"])], [(c["method"], c["gates"]) for c in row["contracts"]])
		lines = (REPO_ROOT / row["path"]).read_text(encoding="utf-8").splitlines()
		self.assertIn(f"void {method}(", lines[row["contracts"][0]["line"] - 1])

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
