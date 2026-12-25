#!/usr/bin/env python3
# MIT License
# Copyright (c) 2026 microProject

"""Find the preceding successful master screen review, not the preceding ordinary CI run."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import struct
import zlib

ARTIFACT_NAME = "screen-review"
WORKFLOW_PATH = ".github/workflows/gui-acceptance.yml"


def gh_json(endpoint, paginate=False):
    command = ["gh", "api"]
    if paginate:
        command += ["--paginate"]
    result = subprocess.run(command + [endpoint], check=True, stdout=subprocess.PIPE, encoding="utf-8")
    if not paginate:
        return json.loads(result.stdout)
    # Older gh versions concatenate one complete JSON object per API page.
    decoder = json.JSONDecoder()
    pages = []
    remaining = result.stdout.lstrip()
    while remaining:
        page, end = decoder.raw_decode(remaining)
        pages.append(page)
        remaining = remaining[end:].lstrip()
    return pages


def previous_review(repo, current_run, fetch=gh_json):
    """Return the newest compatible, available artifact's workflow run, or None."""
    prefix = f"repos/{repo}/actions"
    current_created = fetch(f"{prefix}/runs/{current_run}")["created_at"]
    pages = fetch(f"{prefix}/artifacts?name={ARTIFACT_NAME}&per_page=100", True)
    artifacts = []
    for page in pages:
        for artifact in page["artifacts"]:
            run = artifact.get("workflow_run") or {}
            # Comparing an old rerun against a newer run would reverse the history.
            # Timestamps have second precision; ties cannot prove precedence.
            if (artifact["name"] == ARTIFACT_NAME and not artifact["expired"]
                    and artifact["created_at"] < current_created
                    and run.get("head_branch") == "master"
                    and run.get("id") and run["id"] != current_run
                    and run.get("repository_id") is not None
                    and run.get("repository_id") == run.get("head_repository_id")):
                artifacts.append(artifact)
    # The artifact list is paginated; choose globally by creation time and ID.
    for artifact in sorted(artifacts, key=lambda a: (a["created_at"], a["id"]), reverse=True):
        run_id = artifact["workflow_run"]["id"]
        run = fetch(f"{prefix}/runs/{run_id}")
        if (run["status"] != "completed" or run["head_branch"] != "master"
                or run["created_at"] >= current_created
                or run["event"] not in ("schedule", "workflow_dispatch")
                or run["path"].split("@", 1)[0] != WORKFLOW_PATH):
            continue
        jobs = fetch(f"{prefix}/runs/{run_id}/jobs?filter=latest&per_page=100", True)
        if any(job["name"] == "Screen review" and job["conclusion"] == "success"
               for page in jobs for job in page["jobs"]):
            return run_id
    return None


def validate_png(path):
    """Reject missing, truncated, corrupt or obviously non-image artifacts before publication."""
    data = path.read_bytes()
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError(f"Invalid PNG signature: {path.name}")
    offset = 8
    first = True
    has_data = False
    while offset + 12 <= len(data):
        length = struct.unpack_from(">I", data, offset)[0]
        end = offset + 12 + length
        if end > len(data):
            break
        kind = data[offset + 4:offset + 8]
        body = data[offset + 8:end - 4]
        crc = struct.unpack_from(">I", data, end - 4)[0]
        if zlib.crc32(kind + body) != crc:
            raise ValueError(f"Corrupt PNG chunk: {path.name}")
        if first:
            if kind != b"IHDR" or length != 13 or min(struct.unpack_from(">II", body)) == 0:
                raise ValueError(f"Invalid PNG header: {path.name}")
            first = False
        if kind == b"IDAT" and length:
            has_data = True
        if kind == b"IEND":
            if length == 0 and end == len(data) and has_data:
                return
            break
        offset = end
    raise ValueError(f"Incomplete PNG: {path.name}")


def download_previous_review(repo, current_run, destination, fetch=gh_json, run=subprocess.run):
    previous = previous_review(repo, current_run, fetch)
    if previous is None:
        print("No previous successful master screen-review artifact is available.")
        return
    # A partial download must never be mistaken for the previous review.
    # Publish the comparison directory only after its primary pictures are present.
    with tempfile.TemporaryDirectory(dir=destination.parent) as tmp:
        staging = Path(tmp) / "artifact"
        run(["gh", "run", "download", str(previous), "--repo", repo,
             "--name", ARTIFACT_NAME, "--dir", str(staging)], check=True)
        pictures = list((staging / "review").glob("*.png"))
        if not 1 <= len(pictures) <= 60:
            raise ValueError(f"Previous review {previous} has {len(pictures)} primary pictures; expected 1 to 60")
        for picture in pictures:
            validate_png(picture)
        staging.rename(destination)
    print(f"Comparing with run {previous} ({len(pictures)} primary pictures)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    download_previous_review(os.environ["GITHUB_REPOSITORY"], int(os.environ["GITHUB_RUN_ID"]), args.destination)
