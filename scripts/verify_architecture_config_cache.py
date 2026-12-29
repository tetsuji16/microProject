#!/usr/bin/env python3
"""Prove the architecture checks reuse configuration and still reject violations.

The two clean executions use the ordinary checkout. Negative fixtures only use
a disposable Git worktree of the exact checked-out commit; no test mutates the
build checkout or any source used by the following build step.
"""
from __future__ import annotations

import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BOUNDARY_TASKS = (
    "verifyArchitectureBoundaries",
    "verifyArchitectureBoundaryFixtures",
    "verifyNamingConventions",
    "verifyTestTasksEnabled",
    "verifyDependencyAllowlist",
    "verifyThirdPartyNotices",
)
SOURCE_PROBE = Path("modules/microproject_core/src/main/java/com/microproject/util/ArchitectureCacheProbe.java")
UI_BUILD = Path("modules/microproject_ui/build.gradle.kts")


def run_gradle(directory: Path, tasks: tuple[str, ...], *, expected: str | None = None,
               reuse: bool | None = None) -> str:
    command = [
        "bash", "./gradlew", *tasks, "--configuration-cache",
        "--configuration-cache-problems=fail", "--console=plain",
    ]
    completed = subprocess.run(command, cwd=directory, text=True,
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=False)
    output = completed.stdout
    print(output, end="", flush=True)
    reused = "Reusing configuration cache" in output or "Configuration cache entry reused" in output
    if expected is None:
        if completed.returncode:
            raise RuntimeError(f"Architecture verification failed: {completed.returncode}")
    elif not completed.returncode or expected not in output:
        raise RuntimeError(f"Expected architecture rejection was not observed: {expected}")
    if "problems were found storing the configuration cache" in output or "Configuration cache entry discarded" in output:
        raise RuntimeError("Architecture verification discarded its configuration cache")
    if reuse is not None and reused != reuse:
        raise RuntimeError(f"Unexpected configuration-cache reuse state: expected {reuse}, observed {reused}")
    return output


def exercise_fixtures(worktree: Path, run=run_gradle) -> None:
    # Like the real gate, run against the whole module graph rather than a mock predicate.
    tasks = ("verifyArchitectureBoundaries",)
    probe = worktree / SOURCE_PROBE
    build = worktree / UI_BUILD
    if probe.exists():
        raise RuntimeError(f"Probe path is already occupied: {probe}")
    original_build = build.read_bytes()
    run(worktree, tasks)
    try:
        # Valid Java source, but a core infrastructure leaf cannot depend on a task model.
        probe.write_text(
            "package com.microproject.util;\n"
            "import com.microproject.model.task.Task;\n"
            "class ArchitectureCacheProbe { Task task; }\n",
            encoding="utf-8",
        )
        output = run(worktree, tasks, expected="Core leaf packages")
        if "ArchitectureCacheProbe.java" not in output:
            raise RuntimeError("Source probe was not the reported boundary violation")
    finally:
        probe.unlink(missing_ok=True)

    run(worktree, tasks)
    try:
        # Exchange is allowed in UI only at runtime. Changing the build input must
        # invalidate the cached declarations/graph and reject the actual compile path.
        build.write_bytes(original_build + b'\n\ndependencies { implementation(project(":microproject_exchange")) }\n')
        run(worktree, tasks, expected="UI requires exchange only at runtime", reuse=False)
    finally:
        build.write_bytes(original_build)

    run(worktree, tasks)


def main() -> None:
    run_gradle(ROOT, BOUNDARY_TASKS)
    run_gradle(ROOT, BOUNDARY_TASKS, reuse=True)
    with tempfile.TemporaryDirectory(prefix="microproject-architecture-cache-") as directory:
        worktree = Path(directory) / "checkout"
        subprocess.run(["git", "worktree", "add", "--detach", "--quiet", str(worktree), "HEAD"],
                       cwd=ROOT, check=True)
        try:
            exercise_fixtures(worktree)
        finally:
            subprocess.run(["git", "worktree", "remove", "--force", str(worktree)],
                           cwd=ROOT, check=True)
    print("Architecture configuration-cache reuse and both rejection fixtures verified.")


if __name__ == "__main__":
    main()
