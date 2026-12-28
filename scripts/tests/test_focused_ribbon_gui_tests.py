import json
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from focused_ribbon_gui_tests import (selectors, fixed_selectors, visual_methods, VISUAL_TAB,
                                     VISUAL_KEYTIP, COLLAPSED_KEYTIP_METHOD)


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

    def test_visual_scale_selects_exact_methods_without_known_skip(self):
        normal, medium, high = (visual_methods(scale) for scale in ("1.0", "1.25", "1.5"))
        self.assertEqual(medium, high)
        self.assertEqual(10, sum(map(len, normal.values())))
        self.assertEqual(10, sum(map(len, high.values())))
        self.assertEqual((COLLAPSED_KEYTIP_METHOD,), normal[VISUAL_KEYTIP])
        self.assertEqual(normal[VISUAL_KEYTIP], high[VISUAL_KEYTIP])
        self.assertNotIn(VISUAL_KEYTIP, visual_methods("1.0", keytips_already_selected=True))
        self.assertEqual(9, sum(map(len, visual_methods("1.0", keytips_already_selected=True).values())))
        self.assertEqual(normal[VISUAL_TAB][1:], high[VISUAL_TAB][1:])
        self.assertEqual("mouseClickSelectsEveryRibbonTabExactlyOnceAndKeepsTheCommandSurfaceVisible", normal[VISUAL_TAB][0])
        self.assertEqual("highDpiRibbonCommandFamiliesRemainContainedAndNonOverlapping", high[VISUAL_TAB][0])
        for invalid in (None, "2.0"):
            with self.assertRaises(ValueError):
                visual_methods(invalid)

    def test_fixed_visual_selection_fails_closed_without_discovering_unrelated_tests(self):
        source = "@Test void target() {} @Test @Timeout(2) void unrelated() {}"
        self.assertEqual(["a.b.C.target"], fixed_selectors(source, "a.b.C", ("target",)))
        for invalid in ("@Test void unrelated() {}", "@Test void target() {} @Test void target() {}",
                        "@Test @Timeout(2) void target() {}"):
            with self.assertRaises(ValueError):
                fixed_selectors(invalid, "a.b.C", ("target",))
        with self.assertRaises(ValueError):
            fixed_selectors(source, "a.b.C", ("target", "target"))

def evaluate(expression, github):
    """Evaluate the small subset of GitHub expressions that this workflow uses."""
    def lookup(path):
        values = [github]
        for name in path.split(".")[1:]:
            if name == "*":
                values = [item for value in values for item in value]
            else:
                values = [(value or {}).get(name) for value in values]
        return values if ".*." in path else values[0]

    def translate(token):
        if token.startswith("'"):
            return token
        if token.startswith("github."):
            return f"lookup({token!r})"
        return {"&&": " and ", "||": " or ", "!": " not "}.get(token, token)

    tokens = re.findall(r"'[^']*'|github\.[\w.*]+|&&|\|\||[!=]=|!|[\w]+|[(),]|\s+", expression)
    assert "".join(tokens) == expression, "unsupported expression: " + expression
    return eval("".join(map(translate, tokens)), {  # the expression comes from this repository's own workflow
        "lookup": lookup, "fromJSON": json.loads,
        "contains": lambda values, item: item in (values or ""),
        "format": lambda text, *values: text.format(*values)})


class FocusedRibbonTriggerTest(unittest.TestCase):
    MARKER = "<!-- ribbon-matrix:keytip -->"

    @classmethod
    def setUpClass(cls):
        root = Path(__file__).resolve().parents[2]
        workflow = (root / ".github/workflows/focused-ribbon-gui.yml").read_text(encoding="utf-8")
        cls.group = re.search(r"(?m)^  group: (.+)$", workflow).group(1)
        cls.condition = re.search(r"(?m)^    if: \$\{\{ (.+) \}\}$", workflow).group(1)
        assert re.search(r"(?m)^  cancel-in-progress: true$", workflow)

    def event(self, action, run_id, labels=(), body="", label=None):
        event = {"action": action, "pull_request": {
            "number": 7, "body": body, "labels": [{"name": name} for name in labels],
            "head": {"repo": {"full_name": "owner/repo"}}}}
        if label:
            event["label"] = {"name": label}
        return {"repository": "owner/repo", "run_id": run_id, "event": event}

    def outcome(self, github):
        group = re.sub(r"\$\{\{ (.+?) \}\}", lambda match: str(evaluate(match.group(1), github)), self.group)
        return group, bool(evaluate(self.condition, github))

    def test_unrelated_label_neither_cancels_nor_repeats_a_running_matrix(self):
        for labels, body in ((("keytip-matrix",), ""), (("task-form-matrix",), ""),
                             (("visual-matrix",), ""), ((), "<!-- ribbon-matrix:visual -->"), ((), self.MARKER)):
            running, runs = self.outcome(self.event("synchronize", 100, labels, body))
            self.assertTrue(runs)
            for number, unrelated in enumerate(("documentation", "area: ui", "keytip", "matrix"), 101):
                with self.subTest(labels=labels, body=body, unrelated=unrelated):
                    group, runs = self.outcome(self.event("labeled", number, (*labels, unrelated), body, unrelated))
                    self.assertNotEqual(group, running, "the same group would cancel the running matrix")
                    self.assertFalse(runs, "an unrelated label must not start the six legs again")

    def test_two_unrelated_labels_do_not_share_a_group(self):
        first, _ = self.outcome(self.event("labeled", 1, ("bug",), self.MARKER, "bug"))
        second, _ = self.outcome(self.event("labeled", 2, ("bug", "chore"), self.MARKER, "chore"))
        self.assertNotEqual(first, second)

    def test_opt_in_label_and_new_commit_still_replace_the_running_matrix(self):
        running, _ = self.outcome(self.event("opened", 1, (), self.MARKER))
        for github in (self.event("labeled", 2, ("keytip-matrix",), "", "keytip-matrix"),
                       self.event("labeled", 3, ("bug", "task-form-matrix"), self.MARKER, "task-form-matrix"),
                       self.event("labeled", 6, ("visual-matrix",), "", "visual-matrix"),
                       self.event("opened", 7, (), "<!-- ribbon-matrix:visual -->"),
                       self.event("synchronize", 4, ("keytip-matrix", "bug")),
                       self.event("reopened", 5, (), self.MARKER)):
            with self.subTest(github=github):
                self.assertEqual(self.outcome(github), (running, True))

    def test_no_opt_in_starts_nothing(self):
        for github in (self.event("opened", 1), self.event("synchronize", 2, ("bug",)),
                       self.event("labeled", 3, ("bug",), "", "bug")):
            with self.subTest(github=github):
                self.assertFalse(self.outcome(github)[1])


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
        self.assertIn("$targets += 'ribbon-visual'", workflow)
        self.assertIn("contains(github.event.pull_request.body, '<!-- ribbon-matrix:visual -->')", workflow)
        self.assertIn("python $selectorScript --scale $Scale @FocusedRibbonMatrix", runner)
        self.assertIn('Invoke-GuiGate "focused-ribbon-$Locale-$safeScale" $focusedArgs 1200 -requiredTests $required', runner)
        self.assertIn("150% is supported only by explicit targeted GUI tests", runner)
        gui_build = (root / "modules/microproject_ui/build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('val focusedOnlyUnselectedVisualClass = "com.microproject.ui.ribbon.RibbonUnselectedVisualGuiAcceptanceTest"', gui_build)
        self.assertIn("add(focusedOnlyUnselectedVisualClass)", gui_build)
        self.assertIn("if (onlyClass == null && !guiTestFocusedRibbonMatrix) exclude(focusedOnlyUnselectedVisualClass", gui_build)
        self.assertIn("guiTestFocusedRibbonMatrix=true", runner)
        setup = re.search(r"(?ms)^      - name: Prepare actual visual-matrix desktop\n(.*?)(?=^      - )", workflow).group(1)
        self.assertIn("if: ${{ contains(github.event.pull_request.labels.*.name, 'visual-matrix') || contains(github.event.pull_request.body, '<!-- ribbon-matrix:visual -->') }}", setup)
        self.assertIn("set-focused-visual-display-resolution.ps1", setup)
        display = (root / ".github/scripts/set-focused-visual-display-resolution.ps1").read_text()
        self.assertIn("$env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_OS -ne 'Windows'", display)
        self.assertIn("[GuiDisplaySettings]::ChangeDisplaySettings([ref]$mode, [GuiDisplaySettings]::TestMode)", display)
        self.assertIn("[GuiDisplaySettings]::ChangeDisplaySettings([ref]$mode, 0)", display)
        self.assertIn("if ($actual.Width -ne $Width -or $actual.Height -ne $Height)", display)
        self.assertNotIn("CDS_UPDATEREGISTRY", display)
        capture = (root / "modules/microproject_ui/src/guiTest/java/com/microproject/ui/ribbon/RibbonUnselectedVisualGuiAcceptanceTest.java").read_text()
        self.assertIn("Math.round(screen.width * transform.getScaleX())", capture)
        self.assertIn("Math.round(screen.height * transform.getScaleY())", capture)


if __name__ == "__main__":
    unittest.main()
