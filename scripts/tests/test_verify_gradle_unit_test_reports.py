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
"""Exercise the ordinary Build workflow's unit-test evidence checker CLI."""

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "verify_gradle_unit_test_reports.py"
PASS = '<testcase name="pass" classname="Example"/>'
SKIP = '<testcase name="skip" classname="Example"><skipped/></testcase>'
FAIL = '<testcase name="fail" classname="Example"><failure/></testcase>'
ERROR = '<testcase name="error" classname="Example"><error/></testcase>'


def suite(cases: str, tests: int, skipped: int = 0, failures: int = 0, errors: int = 0) -> str:
	return (
		f'<testsuite tests="{tests}" skipped="{skipped}" failures="{failures}" errors="{errors}">'
		f"{cases}</testsuite>"
	)


class TestVerifyGradleUnitTestReports(unittest.TestCase):
	def test_checks_generated_names_in_factory_reports(self):
		report = suite(PASS + PASS, 2)
		self.assertEqual(0, self.run_fixture(report).returncode)
		result = self.run_fixture(report, "class Example { @TestFactory Stream<DynamicTest> cases() {} }")
		self.assertNotEqual(0, result.returncode)
		self.assertIn("duplicate dynamic test name", result.stderr)

	def run_fixture(self, second_report: str | None, source: str = "class Example {}") -> subprocess.CompletedProcess:
		with tempfile.TemporaryDirectory() as directory:
			root = Path(directory)
			for module, report in [("core", suite(PASS + SKIP, 2, skipped=1)), ("ui", second_report)]:
				project = root / "modules" / module
				sources = project / "src/test/java"
				sources.mkdir(parents=True)
				(sources / "Example.java").write_text(source, encoding="utf-8")
				if report is not None:
					report_dir = project / "build/test-results/test"
					report_dir.mkdir(parents=True)
					(report_dir / "TEST-Example.xml").write_text(report, encoding="utf-8")
			gui_only = root / "modules/gui-only/src/guiTest/java"
			gui_only.mkdir(parents=True)
			(gui_only / "Robot.java").write_text("class Robot {}", encoding="utf-8")
			return subprocess.run(
				[sys.executable, str(SCRIPT), "--root", str(root)],
				capture_output=True, text=True, check=False,
			)

	def test_reports_passes_and_intentional_skips_separately(self) -> None:
		result = self.run_fixture(suite(PASS, 1))
		self.assertEqual(0, result.returncode, result.stderr)
		self.assertIn("core: passed=1, skipped=1", result.stdout)
		self.assertIn("ui: passed=1, skipped=0", result.stdout)
		self.assertNotIn("gui-only", result.stdout + result.stderr)

	def test_a_green_module_does_not_hide_missing_or_invalid_evidence_elsewhere(self) -> None:
		for report, reason in (
			(None, "no Gradle unit-test XML reports"),
			(suite("", 0), "insufficient passing unit-test evidence"),
			(suite(SKIP, 1, skipped=1), "insufficient passing unit-test evidence"),
			(suite(PASS + FAIL, 2, failures=1), "insufficient passing unit-test evidence"),
			(suite(PASS + ERROR, 2, errors=1), "insufficient passing unit-test evidence"),
			("<testsuite>", "no element found"),
			(suite(PASS, 2), "tests does not match testcase results"),
			(suite(PASS + SKIP, 2), "skipped does not match testcase results"),
			(suite(PASS + FAIL, 2), "failures does not match testcase results"),
			(suite(PASS + ERROR, 2), "errors does not match testcase results"),
		):
			with self.subTest(report=report):
				result = self.run_fixture(report)
				self.assertEqual(1, result.returncode, result.stdout)
				self.assertIn("core: passed=1, skipped=1", result.stdout)
				self.assertIn(reason, result.stderr)

	def test_gui_leg_uses_the_same_receipt_contract(self) -> None:
		with tempfile.TemporaryDirectory() as directory:
			report_dir = Path(directory)
			report_file = report_dir / "TEST-Example.xml"
			for report, expected in (
				(suite(SKIP, 1, skipped=1), 1),
				(suite("", 1), 1),
				(suite(PASS + FAIL, 2, failures=1), 1),
				(suite(PASS + SKIP, 2, skipped=1), 0),
			):
				with self.subTest(report=report):
					report_file.write_text(report, encoding="utf-8")
					result = subprocess.run([sys.executable, str(SCRIPT),
						"--gui-reports", str(report_dir)], capture_output=True, text=True, check=False)
					self.assertEqual(expected, result.returncode, result.stderr)
					self.assertIn("GUI gate", result.stdout + result.stderr)
