import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from focused_ribbon_gui_tests import selectors


class FocusedRibbonSelectorsTest(unittest.TestCase):
    def test_exact_plain_methods_ignore_comments_and_strings(self):
        source = '''
        class Example {
          // @Test void hidden() {}
          String sample = "@Test void notCode() {}";
          @Test
          void first() {}
          @org.junit.jupiter.api.Test
          void second() throws Exception {}
        }
        '''
        self.assertEqual(selectors(source, "x.y.Example", {"first"}),
                         ["x.y.Example.first", "x.y.Example.second"])

    def test_missing_duplicate_or_other_junit_shape_rejected(self):
        for source in (
            "",
            "@Test void other() {}",
            "@Test void first() {} @Test void first() {}",
            "@Test void first() {} @ParameterizedTest void extra() {}",
            "@Test @Timeout(2) void first() {}",
        ):
            with self.subTest(source=source), self.assertRaises(ValueError):
                selectors(source, "x.y.Example", {"first"})

class FocusedRibbonWorkflowPolicyTest(unittest.TestCase):
    def test_only_opt_in_fixed_targets_and_exact_head(self):
        root = Path(__file__).resolve().parents[2]
        workflow = (root / ".github/workflows/focused-ribbon-gui.yml").read_text()
        runner = (root / ".github/scripts/run-gui-acceptance.ps1").read_text(encoding="utf-8-sig")
        self.assertIn("pull_request:", workflow)
        self.assertNotIn("pull_request_target:", workflow)
        self.assertIn("if: ${{ github.event.pull_request.head.repo.full_name == github.repository && (", workflow)
        self.assertIn("contains(github.event.pull_request.labels.*.name, 'keytip-matrix') || contains(github.event.pull_request.body, '<!-- ribbon-matrix:keytip -->')", workflow)
        self.assertIn("contains(github.event.pull_request.labels.*.name, 'task-form-matrix') || contains(github.event.pull_request.body, '<!-- ribbon-matrix:task-form -->')", workflow)
        self.assertNotIn("${{ github.event.pull_request.body }}", workflow)
        self.assertIn("types: [opened, reopened, synchronize, labeled]", workflow)
        self.assertIn("ref: ${{ github.event.pull_request.head.sha }}", workflow)
        self.assertIn("persist-credentials: false", workflow)
        self.assertIn("locale: [ja, en]", workflow)
        self.assertIn("scale: ['1.0', '1.25', '1.5']", workflow)
        self.assertIn("fail-fast: false", workflow)
        self.assertIn("$targets += 'keytips'", workflow)
        self.assertIn("$targets += 'task-form'", workflow)
        self.assertIn('Invoke-GuiGate "focused-ribbon-$Locale-$safeScale" $focusedArgs 1200 -requiredTests $required', runner)
        self.assertIn("150% is supported only by explicit targeted GUI tests", runner)


if __name__ == "__main__":
    unittest.main()
