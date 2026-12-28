import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verify_architecture_config_cache import SOURCE_PROBE, UI_BUILD, exercise_fixtures, run_gradle


class ArchitectureCacheProbeTest(unittest.TestCase):
    def fixture(self, root):
        probe = root / SOURCE_PROBE
        probe.parent.mkdir(parents=True)
        build = root / UI_BUILD
        build.parent.mkdir(parents=True, exist_ok=True)
        original = b"dependencies {}\r\n"
        build.write_bytes(original)
        return probe, build, original

    def test_both_probes_use_real_paths_and_restore_original_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            probe, build, original = self.fixture(root)
            seen = []

            def run(worktree, tasks, *, expected=None, reuse=None):
                self.assertEqual(root, worktree)
                self.assertEqual(("verifyArchitectureBoundaries",), tasks)
                seen.append(expected)
                if expected == "Core leaf packages":
                    self.assertTrue(probe.is_file())
                    self.assertIn("import com.microproject.model.task.Task;", probe.read_text())
                    return "Core leaf packages: ArchitectureCacheProbe.java"
                if expected == "UI requires exchange only at runtime":
                    self.assertFalse(probe.exists())
                    self.assertFalse(reuse)
                    self.assertIn(b'implementation(project(":microproject_exchange"))', build.read_bytes())
                    return expected
                self.assertFalse(probe.exists())
                self.assertEqual(original, build.read_bytes())
                return "ok"

            exercise_fixtures(root, run=run)
            self.assertEqual([None, "Core leaf packages", None, "UI requires exchange only at runtime", None], seen)
            self.assertFalse(probe.exists())
            self.assertEqual(original, build.read_bytes())

    def test_source_and_build_are_restored_even_if_checks_fail(self):
        for expected_failure in ("Core leaf packages", "UI requires exchange only at runtime"):
            with self.subTest(expected_failure=expected_failure), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                probe, build, original = self.fixture(root)

                def run(worktree, tasks, *, expected=None, reuse=None):
                    if expected == expected_failure:
                        raise RuntimeError("simulated execution failure")
                    if expected == "Core leaf packages":
                        return "ArchitectureCacheProbe.java"
                    return "ok"

                with self.assertRaisesRegex(RuntimeError, "simulated execution failure"):
                    exercise_fixtures(root, run=run)
                self.assertFalse(probe.exists())
                self.assertEqual(original, build.read_bytes())

    @patch("verify_architecture_config_cache.subprocess.run")
    def test_strict_cache_reuse_and_expected_violation_receipts(self, run):
        run.return_value = subprocess.CompletedProcess([], 0, "Reusing configuration cache.\n")
        run_gradle(Path("."), ("verifyArchitectureBoundaries",), reuse=True)
        args = run.call_args.args[0]
        self.assertIn("--configuration-cache-problems=fail", args)
        run.return_value = subprocess.CompletedProcess([], 1, "UI requires exchange only at runtime\n")
        run_gradle(Path("."), ("verifyArchitectureBoundaries",), expected="UI requires exchange only at runtime", reuse=False)
        with self.assertRaises(RuntimeError):
            run_gradle(Path("."), ("verifyArchitectureBoundaries",), expected="different failure")
        run.return_value = subprocess.CompletedProcess([], 0, "Configuration cache entry discarded")
        with self.assertRaises(RuntimeError):
            run_gradle(Path("."), ("verifyArchitectureBoundaries",))


if __name__ == "__main__":
    unittest.main()
