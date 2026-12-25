# MIT License
# Copyright (c) 2026 microProject

import json
from pathlib import Path
import subprocess
import struct
import zlib
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
import screen_review_baseline as baseline


class WeeklyReviewWorkflowTest(unittest.TestCase):
    def test_unrelated_completed_runs_cannot_hide_the_previous_screen_review(self):
        # The last ten successful builds can have no screenshot artifacts, while a
        # valid previous weekly review exists. Selection must start from artifacts.
        text = (ROOT / ".github/workflows/gui-acceptance.yml").read_text()
        job = text.split("  screen-review:", 1)[1].split("  gui-acceptance:", 1)[0]
        self.assertNotIn("gh run list", job)
        self.assertIn("python scripts/screen_review_baseline.py", job)


REPO = "tetsuji16/microProject"
PREFIX = f"repos/{REPO}/actions"


def artifact(run, day, *, name="screen-review", expired=False, branch="master", head_repository=123):
    return {"id": run + 1000, "name": name, "expired": expired, "created_at": f"2026-12-{day:02d}T00:00:00Z",
            "workflow_run": {"id": run, "head_branch": branch, "repository_id": 123,
                             "head_repository_id": head_repository}}


def run_metadata(event="workflow_dispatch", status="completed", path=baseline.WORKFLOW_PATH, day=1):
    return {"head_branch": "master", "event": event, "status": status, "path": path,
            "created_at": f"2026-12-{day:02d}T00:00:00Z"}


def real_png():
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(b"\x00\xff\x00\x00"))
        + chunk(b"IEND", b""))


class PreviousReviewTest(unittest.TestCase):
    def test_pages_filter_wrong_current_expired_fork_and_failed_review(self):
        # Simulate many intervening ordinary CI runs by providing valid
        # artifact metadata directly, including a candidate on a later page.
        responses = {
            (f"{PREFIX}/runs/20", False): run_metadata(day=21),
            (f"{PREFIX}/artifacts?name=screen-review&per_page=100", True): [
                {"artifacts": [artifact(20, 20), artifact(19, 19, expired=True), artifact(18, 18, branch="other"),
                               artifact(17, 17, head_repository=456), artifact(16, 16, name="different"),
                               artifact(15, 15), artifact(14, 14), artifact(13, 13), artifact(4, 4)]},
                {"artifacts": [artifact(6, 6), artifact(5, 5)]}],
            (f"{PREFIX}/runs/15", False): run_metadata(status="in_progress"),
            (f"{PREFIX}/runs/14", False): run_metadata(event="push"),
            (f"{PREFIX}/runs/13", False): run_metadata(),
            (f"{PREFIX}/runs/13/jobs?filter=latest&per_page=100", True): [
                {"jobs": [{"name": "Screen review", "conclusion": "failure"}]}],
            (f"{PREFIX}/runs/6", False): run_metadata(event="schedule"),
            (f"{PREFIX}/runs/6/jobs?filter=latest&per_page=100", True): [
                {"jobs": [{"name": "Full GUI suite", "conclusion": "failure"}]},
                {"jobs": [{"name": "Screen review", "conclusion": "success"}]}],
        }
        def fetch(path, paginate=False):
            return responses[path, paginate]
        self.assertEqual(6, baseline.previous_review(REPO, 20, fetch))

    def test_empty_artifact_list_does_not_create_a_baseline_directory(self):
        with tempfile.TemporaryDirectory() as work:
            destination = Path(work) / "before"
            download = Mock()
            baseline.download_previous_review(REPO, 20, destination,
                fetch=lambda path, paginate=False: [{"artifacts": []}] if paginate else run_metadata(day=20), run=download)
            download.assert_not_called()
            self.assertFalse(destination.exists())

    def test_download_requires_a_real_primary_picture_inventory(self):
        def fetch(path, paginate=False):
            if "/artifacts?" in path:
                return [{"artifacts": [artifact(4, 4)]}]
            if "/jobs?" in path:
                return [{"jobs": [{"name": "Screen review", "conclusion": "success"}]}]
            return run_metadata(day=20 if path.endswith("/20") else 1)
        with tempfile.TemporaryDirectory() as work:
            destination = Path(work) / "before"
            def download(args, check):
                self.assertEqual(["gh", "run", "download", "4", "--repo", REPO, "--name", "screen-review",
                    "--dir"], args[:-1])
                self.assertTrue(check)
                review = Path(args[-1]) / "review"
                review.mkdir(parents=True)
            with self.assertRaisesRegex(ValueError, "0 primary pictures"):
                baseline.download_previous_review(REPO, 20, destination, fetch=fetch, run=download)
            self.assertFalse(destination.exists())

            def good_download(args, check):
                download(args, check)
                (Path(args[-1]) / "review" / "view-gantt.png").write_bytes(real_png())
            baseline.download_previous_review(REPO, 20, destination, fetch=fetch, run=good_download)
            self.assertEqual(real_png(), (destination / "review/view-gantt.png").read_bytes())

    def test_gh_api_reads_concatenated_pages_and_propagates_errors(self):
        with patch.object(baseline.subprocess, "run") as invoke:
            pages = [{"artifacts": []}, {"artifacts": [1]}]
            invoke.return_value = subprocess.CompletedProcess([], 0,
                stdout=json.dumps(pages[0]) + "\n" + json.dumps(pages[1]))
            self.assertEqual(pages, baseline.gh_json("test", True))
            invoke.assert_called_once_with(["gh", "api", "--paginate", "test"],
                check=True, stdout=subprocess.PIPE, encoding="utf-8")
            invoke.side_effect = subprocess.CalledProcessError(1, ["gh", "api"])
            with self.assertRaises(subprocess.CalledProcessError):
                baseline.gh_json("test", True)

    def test_rerun_does_not_compare_against_screens_from_its_future(self):
        def fetch(path, paginate=False):
            if "/artifacts?" in path:
                return [{"artifacts": [artifact(999, 24), artifact(50, 20), artifact(5, 5)]}]
            if "/jobs?" in path:
                return [{"jobs": [{"name": "Screen review", "conclusion": "success"}]}]
            value = run_metadata()
            value["created_at"] = "2026-12-20T00:00:00Z" if path.endswith("/20") else "2026-12-05T00:00:00Z"
            return value
        self.assertEqual(5, baseline.previous_review(REPO, 20, fetch))

    def test_invalid_png_cannot_be_published(self):
        def fetch(path, paginate=False):
            if "/artifacts?" in path:
                return [{"artifacts": [artifact(4, 4)]}]
            if "/jobs?" in path:
                return [{"jobs": [{"name": "Screen review", "conclusion": "success"}]}]
            return run_metadata(day=20 if path.endswith("/20") else 1)
        def download(args, check):
            review = Path(args[-1]) / "review"
            review.mkdir(parents=True)
            (review / "view-gantt.png").write_bytes(b"not a PNG")
        with tempfile.TemporaryDirectory() as work:
            destination = Path(work) / "before"
            with self.assertRaises(ValueError):
                baseline.download_previous_review(REPO, 20, destination, fetch=fetch, run=download)
            self.assertFalse(destination.exists())

    def test_png_chunks_must_be_complete_and_have_valid_crc(self):
        valid = real_png()
        damaged = bytearray(valid)
        damaged[45] ^= 1
        with tempfile.TemporaryDirectory() as work:
            picture = Path(work) / "screen.png"
            picture.write_bytes(valid)
            baseline.validate_png(picture)
            for data in (bytes(damaged), valid[:24], valid[:-1], valid + b"trailing"):
                with self.subTest(data=data):
                    picture.write_bytes(data)
                    with self.assertRaises(ValueError):
                        baseline.validate_png(picture)
