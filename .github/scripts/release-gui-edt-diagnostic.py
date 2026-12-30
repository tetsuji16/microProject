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

def verify_group(group, invocation, floor):
    selector = group["filter"]
    cls = selector.rsplit(".", 1)[0] if selector.rsplit(".", 1)[1][:1].islower() else selector
    simple = cls.rsplit(".", 1)[1]
    expected = collections.Counter(group["methods"])
    total = sum(expected.values())
    xmls = sorted(RESULTS.glob("*.xml"))
    require(len(xmls) == 1, f"{selector}: expected one XML, got {xmls}")
    fresh(xmls[0], floor)
    suite = ET.parse(xmls[0]).getroot()
    require(suite.tag == "testsuite" and suite.attrib["name"] == cls, f"{selector}: wrong suite")
    require(all(suite.attrib[k] == "0" for k in ("failures","errors","skipped")), f"{selector}: nonpassing XML")
    require(int(suite.attrib["tests"]) == total, f"{selector}: wrong test count")
    stamp = dt.datetime.fromisoformat(suite.attrib["timestamp"].replace("Z","+00:00"))
    require(stamp.tzinfo is not None and stamp.timestamp() >= floor, f"{selector}: stale suite timestamp")
    cases = suite.findall("testcase")
    require(len(cases) == total and all(c.attrib["classname"] == cls for c in cases), f"{selector}: wrong XML cases")
    require(not any(c.find(tag) is not None for c in cases for tag in ("skipped","failure","error")), f"{selector}: nonpassing testcase")
    names = [c.attrib["name"] for c in cases]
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
        observed[summary["method"]] += 1
    require(observed == expected, f"{selector}: exact method mismatch {observed!r} vs {expected!r}")
    for stem in group["png_stems"]:
        p = invocation / f'{stem}-{os.environ["GUI_LOCALE"]}.png'
        fresh(p, floor)
        raw = p.read_bytes()
        require(raw[:8] == b"\x89PNG\r\n\x1a\n" and raw[12:16] == b"IHDR" and all(struct.unpack(">II", raw[16:24])),
                f"Bad PNG header or dimensions: {p}")
    return {"filter": selector, "suite_xml": str(xmls[0]), "invocation": str(invocation),
            "methods": dict(observed), "tests": total, "pngs": group["png_stems"], "status": "passed"}

def run():
    verify()
    outcomes = []
    for group in MANIFEST["groups"]:
        selector = group["filter"]
        floor = time.time()
        prior = set(ARTIFACTS.glob("focused-*"))
        try:
            subprocess.run(["pwsh","-NoProfile","-NonInteractive","-File",
                            ".github/scripts/run-gui-acceptance.ps1","-Suite","full",
                            "-TestFilter",selector,"-Locale",os.environ["GUI_LOCALE"],
                            "-Scale","1.0"], check=True)
            created = [p for p in set(ARTIFACTS.glob("focused-*")) - prior
                       if p.is_dir() and (p/"gradle-invocation.json").is_file()]
            require(len(created)==1, f"{selector}: wrong number of fresh invocation directories: {created}")
            outcomes.append(verify_group(group, created[0], floor))
        except Exception as exc:
            outcomes.append({"filter":selector,"status":"failed","detail":str(exc)})
        finally:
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
    require(len(sys.argv)==2 and sys.argv[1] in {"verify","run"}, "Expected verify or run")
    (verify if sys.argv[1]=="verify" else run)()
