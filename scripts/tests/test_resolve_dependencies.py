import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import resolve_dependencies as resolver  # noqa: E402

LIMITED = "Could not GET 'https://repo.maven.apache.org/x.pom'. Received status code 429 from server: Too Many Requests"


class ResolveDependenciesTest(unittest.TestCase):
    def resolve(self, *results):
        remaining = list(results)
        waits = []
        lines = []
        code = resolver.resolve(run=lambda: remaining.pop(0), wait=waits.append, log=lines.append)
        self.assertEqual([], remaining, "every prepared attempt must be used")
        return code, waits, "\n".join(lines)

    def test_success_needs_one_attempt_and_lists_the_downloads(self):
        code, waits, log = self.resolve((0, "Downloading https://repo.example/a.jar to C:\\tmp\nBUILD SUCCESSFUL"))
        self.assertEqual((0, []), (code, waits))
        self.assertIn("1 files downloaded", log)
        self.assertIn("https://repo.example/a.jar", log)

    def test_temporary_failures_are_retried_after_a_pause(self):
        for output in (LIMITED, "Received status code 503 from server: Service Unavailable", "Connection reset",
                "Read timed out"):
            with self.subTest(output=output):
                code, waits, _ = self.resolve((1, output), (0, "BUILD SUCCESSFUL"))
                self.assertEqual((0, [60]), (code, waits))

    def test_other_failures_are_not_retried(self):
        for output in ("Received status code 404 from server: Not Found", "Could not find org.example:missing:1.0",
                "Dependency verification failed for configuration ':compileClasspath'",
                "Dependency verification failed\n" + LIMITED):
            with self.subTest(output=output):
                code, waits, _ = self.resolve((1, output))
                self.assertEqual((1, []), (code, waits))

    def test_three_temporary_failures_fail_the_step(self):
        code, waits, _ = self.resolve((1, LIMITED), (1, LIMITED), (1, LIMITED))
        self.assertEqual((1, [60, 120]), (code, waits))


class WorkflowOrderTest(unittest.TestCase):
    def test_dependencies_are_resolved_before_the_first_gradle_step(self):
        workflows = resolver.REPO_ROOT / ".github" / "workflows"
        for name, job in (("build.yml", "  verify:\n"), ("gui-acceptance.yml", "  gui-acceptance:\n")):
            with self.subTest(workflow=name):
                text = (workflows / name).read_text(encoding="utf-8")
                steps = text[text.index("\n" + job):]
                resolve = steps.index("run: python scripts/resolve_dependencies.py")
                self.assertLess(steps.index("gradle/actions/setup-gradle@"), resolve)
                self.assertLess(resolve, steps.index("gradlew"))


if __name__ == "__main__":
    unittest.main()
