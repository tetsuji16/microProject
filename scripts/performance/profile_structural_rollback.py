"""Time actual structural commands, compiling an isolated diagnostic copy of one core class."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classpath", required=True, help="Built core runtime classpath (absolute paths)")
    parser.add_argument("--jdk", type=Path, required=True)
    parser.add_argument("--tasks", type=int, default=10_000)
    parser.add_argument("--rounds", type=int, default=4)
    args = parser.parse_args()
    here = Path(__file__).resolve().parent
    root = here.parent.parent
    original = root / ("modules/microproject_core/src/main/java/com/microproject/"
                       "model/task/CommandRollback.java")
    signature = "void capture(Project project, Collection<?> targets) {"
    source = original.read_text(encoding="utf-8")
    if source.count(signature) != 1:
        raise ValueError("Capture entry point changed; inspect the measurement before running")
    replacement = signature + """
        long bytes = StructuralRollbackProfile.allocated();
        long start = System.nanoTime();
        try { captureTimed(project, targets); }
        finally {
            StructuralRollbackProfile.capturedNanos += System.nanoTime() - start;
            StructuralRollbackProfile.capturedBytes += StructuralRollbackProfile.allocated() - bytes;
            StructuralRollbackProfile.captureCalls++;
        }
    }
    private void captureTimed(Project project, Collection<?> targets) {"""
    with tempfile.TemporaryDirectory() as scratch:
        file = Path(scratch) / original.name
        file.write_text(source.replace(signature, replacement), encoding="utf-8")
        subprocess.run([args.jdk / "bin/javac", "-encoding", "UTF-8", "-proc:none",
                        "-cp", args.classpath, "-d", scratch, file,
                        here / "StructuralRollbackProfile.java"], check=True)
        subprocess.run([args.jdk / "bin/java", "-Xmx1500m", "-Djava.awt.headless=true",
                        "-cp", scratch + os.pathsep + args.classpath,
                        "com.microproject.model.task.StructuralRollbackProfile",
                        str(args.tasks), str(args.rounds)], check=True)


if __name__ == "__main__":
    main()
