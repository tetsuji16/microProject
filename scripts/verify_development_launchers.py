#!/usr/bin/env python3
"""Run the generated development launchers without opening UI or cleaning a real checkout."""

import argparse
import base64
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile


INSTALL = Path("modules/microproject_ui/build/install/microproject_ui")
WRAPPERS = ("launch_installdist.sh", "launch_noexec.sh")
PROBE = r"""
package com.microproject.ui.app;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class Main {
    static void record(String label, String value) {
        System.out.println(label + " " + Base64.getEncoder()
            .encodeToString(value.getBytes(StandardCharsets.UTF_8)));
    }

    public static void main(String[] args) {
        record("cwd", System.getProperty("user.dir"));
        record("classpath", System.getProperty("java.class.path"));
        for (String option : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            record("jvm", option);
        }
        for (String arg : args) {
            record("arg", arg);
        }
        System.exit(Integer.getInteger("launcher.probe.exit", 0));
    }
}
"""


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def temp_entry_counts(directory):
    # Do not print names: a path can contain the account name or other local data.
    counts = {"PerfData pattern": 0, "launcher-argfile pattern": 0, "other": 0}
    for path in directory.rglob("*"):
        parts = path.relative_to(directory).parts
        if "java-args" in parts[-1]:
            category = "launcher-argfile pattern"
        elif parts[0].startswith("hsperfdata_"):
            category = "PerfData pattern"
        else:
            category = "other"
        counts[category] += 1
    return {category: count for category, count in counts.items() if count}


def require_empty_temp(directory, route):
    counts = temp_entry_counts(directory)
    require(not counts, f"{route}: {sum(counts.values())} temporary entries left by category: {counts}")


def checked(command, *, cwd, env, status=0, executable=None, route=None):
    if route is not None:
        require_empty_temp(Path(env["TMP"]), f"Before {route}")
    run = subprocess.run(command, executable=executable, cwd=cwd, env=env,
                         stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=40)
    require(run.returncode == status,
            f"Expected exit {status}, got {run.returncode}: {run.stdout!r}")
    if route is not None:
        require_empty_temp(Path(env["TMP"]), f"After {route}")
    return run.stdout


def write_windows_fixture(source, target):
    # Test the actual delegation and exit code, not the unrelated stop/build actions.
    # Physically remove the stopping code; never run it even in the fixture.
    raw = source.read_text(encoding="utf-8")
    body, separator, _ = raw.partition("\n:StopMicroProjectProcesses\n")
    require(separator and body.count("\ncall :StopMicroProjectProcesses\n") == 1,
            "Cannot safely isolate clean wrapper's process-stop routine")
    body = body.replace("\ncall :StopMicroProjectProcesses\n", "\nrem No processes stopped by this test.\n")
    require("StopMicroProjectProcesses" not in body, "Unexpected stop command in fixture")
    target.write_text(body, encoding="ascii", newline="\r\n")
    (target.parent.parent / "gradlew.bat").write_text(
        '@echo off\nif not "%*"=="clean build installDist --console=plain" exit /b 91\n'
        'for %%I in ("%~dp0.") do if /i not "%CD%"=="%%~fI" exit /b 92\n'
        'echo isolated-build-stub\nexit /b %LAUNCHER_PROBE_GRADLE_EXIT%\n',
        encoding="ascii", newline="\r\n")


def cmd_run(batch, args, *, cwd, env, status):
    # /s removes the outer pair only; the inner quoted batch and argument paths remain.
    # Arguments here are controlled fixture values, not arbitrary user input.
    cmd = env["COMSPEC"]
    quoted = " ".join(f'"{arg}"' for arg in args)
    return checked(f'"{cmd}" /d /s /c ""{batch}" {quoted}"',
                   executable=cmd, cwd=cwd, env=env, status=status,
                   route=f"{Path(batch).name} (expected exit {status})")


def normalized(path):
    return os.path.normcase(os.path.realpath(path))


def receipt(raw, cwd, library, args):
    values = {"cwd": [], "classpath": [], "jvm": [], "arg": []}
    for line in raw.splitlines():
        key, _, data = line.partition(b" ")
        if key in (b"cwd", b"classpath", b"jvm", b"arg"):
            values[key.decode()].append(base64.b64decode(data, validate=True).decode("utf-8"))
    require(len(values["cwd"]) == len(values["classpath"]) == 1, f"Missing JVM receipt: {raw!r}")
    require(normalized(values["cwd"][0]) == normalized(cwd), f"Caller cwd changed: {values['cwd']!r}")
    require(values["arg"] == list(args), f"Incorrect Java arguments: {values['arg']!r}")
    library_path = values["classpath"][0].split(os.pathsep)
    require([normalized(p) for p in library_path[:2]] == [
        normalized(library / "microproject_ui.jar"), normalized(library / "jgoodies-forms-1.9.0.jar")
    ], f"UI compatibility JAR order changed: {library_path!r}")
    require(normalized(library / "probe-other.jar") in [normalized(p) for p in library_path[2:]],
            f"Classpath wildcard no longer includes other dependencies: {library_path!r}")
    required_jvm = {"--enable-native-access=ALL-UNNAMED", "-XX:-UsePerfData"}
    require(required_jvm.issubset(values["jvm"]), f"Missing JVM options: {values['jvm']!r}")
    return values


def verify(root, distribution, bash, temp, prefix):
    project = temp / f"{prefix} project"
    args = ("--fileNames", f"{prefix} one.mpo", "two .mpo", "")
    outside = temp / "caller directory"
    scripts = project / "scripts"
    outside.mkdir()
    scripts.mkdir(parents=True)
    launcher_temp = temp / "launcher-temp"
    launcher_temp.mkdir()
    compiler_temp = temp / "compiler-temp"
    compiler_temp.mkdir()
    log = temp / "child output.log"
    dist = project / INSTALL
    bin_dir = dist / "bin"
    lib = dist / "lib"
    bin_dir.mkdir(parents=True)
    lib.mkdir()
    windows = os.name == "nt"
    generated = bin_dir / "microproject_ui"
    for name in ("microproject_ui", "microproject_ui.bat") if windows else ("microproject_ui",):
        shutil.copy2(distribution / "bin" / name, bin_dir / name)
    for wrapper in WRAPPERS:
        shutil.copy2(root / "scripts" / wrapper, scripts / wrapper)
    if windows:
        win_wrapper = scripts / "run_microproject_clean.bat"
        write_windows_fixture(root / "scripts" / win_wrapper.name, win_wrapper)

    source = temp / "Main.java"
    source.write_text(PROBE, encoding="ascii")
    classes = temp / "classes"
    env = os.environ.copy()
    for key in ("JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "CDPATH"):
        env.pop(key, None)
    env.update(TMP=str(launcher_temp), TEMP=str(launcher_temp), TMPDIR=str(launcher_temp),
               MICROPROJECT_LOG=str(log), JAVA_OPTS="-XX:-UsePerfData",
               MICROPROJECT_UI_OPTS="-Dlauncher.probe.exit=0", LAUNCHER_PROBE_GRADLE_EXIT="0")
    java_home = env.get("JAVA_HOME")
    compiler = "javac.exe" if windows else "javac"
    javac = str(Path(java_home, "bin", compiler)) if java_home else compiler
    # javac initializes a separate VM, outside the launchers' JAVA_OPTS.
    # Do not attribute preparation side effects (for example HotSpot PerfData)
    # to a launcher. Check its own isolated temporary directory on every route.
    compiler_env = dict(env, TMP=str(compiler_temp), TEMP=str(compiler_temp), TMPDIR=str(compiler_temp))
    checked([javac, "-d", str(classes), str(source)], cwd=outside, env=compiler_env)
    compiler_entries = temp_entry_counts(compiler_temp)
    if compiler_entries:
        print(f"Fixture compiler temporary entry counts: {compiler_entries}", flush=True)
    require_empty_temp(launcher_temp, "Before any launcher command")
    with ZipFile(lib / "microproject_ui.jar", "w") as jar:
        jar.write(classes / "com/microproject/ui/app/Main.class", "com/microproject/ui/app/Main.class")
    for name in ("jgoodies-forms-1.9.0.jar", "probe-other.jar"):
        with ZipFile(lib / name, "w"):
            pass

    def test_unix_route(wrapper, entry, cwd, status, case_env):
        if wrapper == "launch_noexec.sh":
            log.unlink(missing_ok=True)
        result = checked([bash, entry, *args], cwd=cwd, env=case_env, status=status,
                         route=f"{wrapper} (CDPATH={case_env.get('CDPATH')!r}, expected exit {status})")
        if wrapper == "launch_noexec.sh":
            return log.read_bytes()
        return result

    for cwd, relative in ((project, True), (outside, False)):
        for cdpath in (None, "."):
            for status in (0, 23):
                case_env = dict(env, MICROPROJECT_UI_OPTS=f"-Dlauncher.probe.exit={status}")
                if cdpath is not None:
                    case_env["CDPATH"] = cdpath
                expected = receipt(checked([bash, generated.as_posix(), *args],
                                           cwd=cwd, env=case_env, status=status,
                                           route=f"Generated shell launcher (expected exit {status})"),
                                   cwd, lib, args)
                for wrapper in WRAPPERS:
                    entry = f"scripts/{wrapper}" if relative else (scripts / wrapper).as_posix()
                    actual = test_unix_route(wrapper, entry, cwd, status, case_env)
                    require(receipt(actual, cwd, lib, args) == expected,
                            f"{wrapper}: JVM invocation differed from generated launcher")

    if windows:
        direct = generated.with_suffix(".bat")
        for cwd, entry in ((project, "scripts\\run_microproject_clean.bat"), (outside, win_wrapper)):
            for status in (0, 23):
                case_env = dict(env, MICROPROJECT_UI_OPTS=f"-Dlauncher.probe.exit={status}")
                expected = receipt(cmd_run(direct, args, cwd=cwd, env=case_env, status=status),
                                   cwd, lib, args)
                clean = cmd_run(entry, args, cwd=cwd, env=case_env, status=status)
                require(b"isolated-build-stub" in clean, "Did not invoke the controlled build stub")
                require(receipt(clean, cwd, lib, args) == expected,
                        "Clean batch delegation differed from generated Windows launcher")
        gradle_failed = cmd_run(win_wrapper, args, cwd=outside,
                                env=dict(env, LAUNCHER_PROBE_GRADLE_EXIT="31"), status=31)
        require(b"isolated-build-stub" in gradle_failed and b"\narg " not in gradle_failed,
                "Clean batch continued to Java after build failed")
        direct.unlink()
        missing = cmd_run(win_wrapper, args, cwd=outside, env=env, status=1)
        require(b"Generated launcher not found" in missing, f"Wrong failure: {missing!r}")

    generated.unlink()
    for wrapper in WRAPPERS:
        missing = checked([bash, f"scripts/{wrapper}", *args], cwd=project,
                          env=dict(env, CDPATH="."), status=1, route=f"Missing launcher via {wrapper}")
        require(b"Generated launcher not found" in missing, f"Wrong failure: {missing!r}")
    require_empty_temp(launcher_temp, "After all launcher commands")
    require(not list(project.rglob("*java-args*")), "Launcher left argument files in the fixture")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bash", default="bash", help="Git Bash executable on Windows")
    parser.add_argument("--distribution", type=Path,
                        help="Existing installDist layout, defaults to the one in this checkout")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    distribution = args.distribution.resolve() if args.distribution else root / INSTALL
    prefixes = ["日本語"]
    if os.name == "nt":
        import ctypes
        # OpenJDK 25 converts the Windows command line through CP_ACP.
        # Always test a path with spaces; also test Japanese when it is representable.
        code_page = ctypes.windll.kernel32.GetACP()
        prefixes = ["Dev"]
        try:
            "日本語".encode(f"cp{code_page}")
        except (LookupError, UnicodeEncodeError):
            print(f"Japanese path not exercised on Windows ANSI code page {code_page}")
        else:
            prefixes.append("日本語")
    for prefix in prefixes:
        with tempfile.TemporaryDirectory(prefix="microproject-dev-launchers-") as temp:
            verify(root, distribution, args.bash, Path(temp), prefix)
        print(f"Development launcher parity passed on {os.name}: {prefix} project")


if __name__ == "__main__":
    main()
