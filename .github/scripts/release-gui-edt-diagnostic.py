"""Temporary exact-source Windows GUI diagnostic, not a replacement for release or smoke."""
import collections
import datetime as dt
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import struct
import shutil

MANIFEST = json.loads(Path(__file__).with_suffix(".json").read_text(encoding="utf-8"))
EVIDENCE = Path("release-gui-edt-evidence")
ARTIFACTS = Path("modules/microproject_ui/build/reports/guiTest-artifacts")
RESULTS = Path("modules/microproject_ui/build/test-results/guiTest")

def require(condition, message):
    if not condition:
        raise RuntimeError(message)

def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()

def verify():
    head = os.environ["EXPECTED_HEAD"]
    locale = os.environ["GUI_LOCALE"]
    require(re.fullmatch("[a-f0-9]{40}", head) and git("rev-parse", "HEAD") == head,
            "Wrong candidate HEAD")
    require(locale in MANIFEST["locale_legs"], "Unexpected locale")
    for path, expected in MANIFEST["source_git_blobs"].items():
        require(git("rev-parse", f"HEAD:{path}") == expected, f"Wrong committed source blob: {path}")
        require(git("hash-object", "--", path) == expected, f"Wrong checked-out source blob: {path}")
    EVIDENCE.mkdir(exist_ok=True)
    (EVIDENCE / "identity.json").write_text(json.dumps({
        "head": head, "locale": locale, "scale": "1.0",
        "manifest": MANIFEST,
        "manifest_sha256": hashlib.sha256(Path(__file__).with_suffix(".json").read_bytes()).hexdigest(),
        "checker_sha256": hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
        "workflow_blob": git("rev-parse", "HEAD:.github/workflows/release-gui-edt-diagnostic.yml"),
    }, indent=2), encoding="utf-8")

def fresh(path, floor):
    require(path.is_file() and path.stat().st_size > 0 and path.stat().st_mtime >= floor,
            f"Absent, empty or stale evidence: {path}")

PAGE_MARGINS = "com.microproject.ui.print.PageMarginsGuiAcceptanceTest"
PAGE_METHODS = (
    "printerStartsWithEqualMarginsAndStopsAtItsLimit",
    "pdfStartsWithEqualMarginsAndKeepsEachEnteredValue",
)
PAGE_EXPECTED = collections.Counter((method, orientation) for method in PAGE_METHODS
                                   for orientation in ("0", "1", "2"))

def verify_page_margins_names(names, expected, child_output):
    require(expected == collections.Counter({method: 3 for method in PAGE_METHODS}),
            "PageMargins method inventory changed")
    # Both parameterized methods use the same explicit display template.
    # Accept either the exact display-only multiset or fully qualified Gradle
    # display labels, never a mixture or arbitrary repeated names.
    display_only = collections.Counter({f"orientation = {n}": 2 for n in ("0", "1", "2")})
    qualified = collections.Counter({f"{method}(int) > orientation = {n}": 1
                                     for method, n in PAGE_EXPECTED})
    require(collections.Counter(names) in (display_only, qualified),
            f"PageMargins wrong XML orientation multiset: {names!r}")
    pattern = re.compile(
        rb"PageMarginsGuiAcceptanceTest > ([A-Za-z][A-Za-z0-9]*)\(int\) > orientation = ([0-9]+) (STARTED|PASSED)",
        flags=re.ASCII)
    started, passed = collections.Counter(), collections.Counter()
    for line in child_output.splitlines():
        line = line.strip()
        if not line.startswith(b"PageMarginsGuiAcceptanceTest >"):
            continue
        match = pattern.fullmatch(line)
        require(match is not None, f"Unexpected PageMargins test event: {line!r}")
        method, n, status = (part.decode("ascii") for part in match.groups())
        key = (method, n)
        require(key in PAGE_EXPECTED, f"Unexpected PageMargins parameter: {key!r}")
        if status == "STARTED":
            started[key] += 1
            require(started[key] == 1, f"Duplicate PageMargins STARTED: {key!r}")
        else:
            require(started[key] == 1, f"PageMargins PASSED without STARTED: {key!r}")
            passed[key] += 1
            require(passed[key] == 1, f"Duplicate PageMargins PASSED: {key!r}")
    require(started == PAGE_EXPECTED and passed == PAGE_EXPECTED,
            f"PageMargins incomplete method/parameter evidence: {started!r}, {passed!r}")

def selftest_page_margins():
    # Independent literals: the actual two tests each execute orientations 1, 0, 2.
    methods = ("printerStartsWithEqualMarginsAndStopsAtItsLimit",
               "pdfStartsWithEqualMarginsAndKeepsEachEnteredValue")
    names = ["orientation = 1", "orientation = 0", "orientation = 2"] * 2
    qualified = [f"{m}(int) > orientation = {n}" for m in methods for n in (1, 0, 2)]
    lines = [f"PageMarginsGuiAcceptanceTest > {m}(int) > orientation = {n} {status}".encode("ascii")
             for m in methods for n in (1, 0, 2) for status in ("STARTED", "PASSED")]
    expected = collections.Counter({methods[0]: 3, methods[1]: 3})
    verify_page_margins_names(names, expected, b"\n".join(lines))
    verify_page_margins_names(qualified, expected, b"\n".join(lines))
    bad_cases = (
        (names[:-1] + ["orientation = 0"], lines),
        (names, lines[:-1]),
        (names, lines + [lines[-1]]),
        (names, [lines[1], lines[0], *lines[2:]]),
        (names, [lines[0].replace(b"orientation = 1", b"orientation = 3"), *lines[1:]]),
        (names, [lines[0].replace(methods[0].encode("ascii"), b"unexpectedMethod"), *lines[1:]]),
    )
    for bad_names, bad_lines in bad_cases:
        try:
            verify_page_margins_names(bad_names, expected, b"\n".join(bad_lines))
        except RuntimeError:
            continue
        raise RuntimeError("PageMargins checker accepted invalid method/orientation evidence")
    print("PageMargins checker selftest: two exact positives and six negatives verified.", flush=True)

def verify_group(group, invocation, floor, child_output):
    selector = group["filter"]
    cls = selector.rsplit(".", 1)[0] if selector.rsplit(".", 1)[1][:1].islower() else selector
    simple = cls.rsplit(".", 1)[1]
    expected = collections.Counter(group["methods"])
    total = sum(expected.values())
    xmls = sorted(RESULTS.glob("*.xml"))
    require(len(xmls) == 1, f"{selector}: expected one XML, got {xmls}")
    fresh(xmls[0], floor)
    saved_xml = invocation / xmls[0].name
    require(not saved_xml.exists(), f"{selector}: previous XML snapshot exists")
    shutil.copy2(xmls[0], saved_xml)
    fresh(saved_xml, floor)
    require(saved_xml.read_bytes() == xmls[0].read_bytes(), f"{selector}: XML copy mismatch")
    print(f"{selector}: XML SHA256 {hashlib.sha256(saved_xml.read_bytes()).hexdigest()}", flush=True)
    suite = ET.parse(saved_xml).getroot()
    require(suite.tag == "testsuite" and suite.attrib["name"] == cls, f"{selector}: wrong suite")
    require(all(suite.attrib[k] == "0" for k in ("failures","errors","skipped")), f"{selector}: nonpassing XML")
    require(int(suite.attrib["tests"]) == total, f"{selector}: wrong test count")
    stamp = dt.datetime.fromisoformat(suite.attrib["timestamp"].replace("Z","+00:00"))
    require(stamp.tzinfo is not None and stamp.timestamp() >= floor, f"{selector}: stale suite timestamp")
    cases = suite.findall("testcase")
    require(len(cases) == total and all(c.attrib["classname"] == cls for c in cases), f"{selector}: wrong XML cases")
    require(not any(c.find(tag) is not None for c in cases for tag in ("skipped","failure","error")), f"{selector}: nonpassing testcase")
    names = [c.attrib["name"] for c in cases]
    if cls == PAGE_MARGINS:
        verify_page_margins_names(names, expected, child_output)
    else:
        require(len(set(names)) == total, f"{selector}: duplicate XML case names")
    # JUnit parameter display spelling varies by runner; require exact methods from
    # independent recorder, exact XML identity/count, and every nonparameter method.
    for method, n in expected.items():
        if n == 1:
            require(sum(name == method or name.startswith(method+"(") for name in names)==1,
                    f"{selector}: XML missing {method}")
    summaries = sorted(invocation.glob("runs/*/*/summary.json"))
    require(len(summaries) == total, f"{selector}: wrong number of recorder summaries")
    observed = collections.Counter()
    for path in summaries:
        fresh(path, floor)
        summary = json.loads(path.read_text(encoding="utf-8"))
        require(summary["class"] == simple and summary["status"] == "passed", f"Nonpassing/wrong recorder: {path}")
        require(summary["durationMillis"] > 0, f"Empty recorder duration: {path}")
        require(summary["counts"]["edt-violation"] == summary["counts"]["uncaught"] == 0, f"EDT/uncaught recorder failure: {path}")
        events = path.with_name("events.jsonl")
        fresh(events, floor)
        rows = [json.loads(line) for line in events.read_text(encoding="utf-8").splitlines()]
        require(sum(row["type"]=="test-start" for row in rows)==1 and
                sum(row["type"]=="test-end" for row in rows)==1 and
                not any(row["type"] in {"edt-violation","uncaught"} for row in rows),
                f"Missing lifecycle or violation in raw recorder: {events}")
        print(f"{selector}: recorder {summary['method']} {path.parent.name} summary SHA256 {hashlib.sha256(path.read_bytes()).hexdigest()} events SHA256 {hashlib.sha256(events.read_bytes()).hexdigest()}", flush=True)
        observed[summary["method"]] += 1
    require(observed == expected, f"{selector}: exact method mismatch {observed!r} vs {expected!r}")
    for stem in group["png_stems"]:
        p = invocation / f'{stem}-{os.environ["GUI_LOCALE"]}.png'
        fresh(p, floor)
        raw = p.read_bytes()
        require(raw[:8] == b"\x89PNG\r\n\x1a\n" and raw[12:16] == b"IHDR" and all(struct.unpack(">II", raw[16:24])),
                f"Bad PNG header or dimensions: {p}")
        print(f"{selector}: PNG {p.name} SHA256 {hashlib.sha256(raw).hexdigest()}", flush=True)
    print(f"{selector}: verified {total} methods {dict(observed)}", flush=True)
    return {"filter": selector, "suite_xml": str(saved_xml), "invocation": str(invocation),
            "methods": dict(observed), "tests": total, "pngs": group["png_stems"], "status": "passed"}

def run():
    selftest_page_margins()
    verify()
    outcomes = []
    for index, group in enumerate(MANIFEST["groups"]):
        selector = group["filter"]
        floor = time.time()
        prior = set(ARTIFACTS.glob("focused-*"))
        try:
            log_path = EVIDENCE / f"group-{index:02d}-child-output.log"
            require(not log_path.exists(), f"Previous child output exists: {log_path}")
            with log_path.open("xb") as transcript, subprocess.Popen(
                    ["pwsh","-NoProfile","-NonInteractive","-File",
                     ".github/scripts/run-gui-acceptance.ps1","-Suite","full",
                     "-TestFilter",selector,"-Locale",os.environ["GUI_LOCALE"],
                     "-Scale","1.0"],
                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT) as child:
                for raw_line in child.stdout:
                    transcript.write(raw_line)
                    print(raw_line.decode("utf-8", errors="replace").rstrip("\r\n"), flush=True)
                exit_code = child.wait()
            fresh(log_path, floor)
            child_output = log_path.read_bytes()
            print(f"{selector}: child output SHA256 {hashlib.sha256(child_output).hexdigest()}", flush=True)
            require(exit_code == 0, f"{selector}: child returned {exit_code}")
            created = [p for p in set(ARTIFACTS.glob("focused-*")) - prior
                       if p.is_dir() and (p/"gradle-invocation.json").is_file()]
            require(len(created)==1, f"{selector}: wrong number of fresh invocation directories: {created}")
            outcomes.append(verify_group(group, created[0], floor, child_output))
        except Exception as exc:
            outcomes.append({"filter":selector,"status":"failed","detail":str(exc)})
            print(f"Targeted GUI group failed: {selector}: {exc}", flush=True)
        finally:
            # Preserve failing XML too, without treating it as fresh verified evidence.
            # Successful XML already has an exact copy in its invocation directory.
            if outcomes[-1]["status"] == "failed":
                diagnosis = EVIDENCE / f"group-{index:02d}-failed-xml"
                diagnosis.mkdir(exist_ok=False)
                for xml in RESULTS.glob("*.xml"):
                    if xml.is_file() and xml.stat().st_mtime >= floor:
                        snapshot = diagnosis / xml.name
                        shutil.copy2(xml, snapshot)
                        print(f"{selector}: failed XML SHA256 {hashlib.sha256(snapshot.read_bytes()).hexdigest()}", flush=True)
            (EVIDENCE/"outcomes.json").write_text(json.dumps(outcomes,indent=2),encoding="utf-8")
    verify()
    passed = sum(result.get("tests", 0) for result in outcomes)
    expected = sum(sum(g["methods"].values()) for g in MANIFEST["groups"])
    summary = f"Exact head {os.environ['EXPECTED_HEAD']} {os.environ['GUI_LOCALE']}/100%: {passed}/{expected} tests verified; no skip, no EDT violation, no uncaught in passing groups."
    print(summary)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
        f.write("\n## Temporary release GUI EDT evidence\n"+summary+"\n")
    require(passed == expected and all(r["status"]=="passed" for r in outcomes), "Targeted GUI evidence failed")

if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8", errors="backslashreplace")
    require(len(sys.argv)==2 and sys.argv[1] in {"verify","run"}, "Expected verify or run")
    (verify if sys.argv[1]=="verify" else run)()
