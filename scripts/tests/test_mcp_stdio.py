"""Black-box contract tests for the optional, local-only MCP stdio reader."""
import hashlib
import json
import runpy
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
import unittest
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SERVER = ROOT / "tools/mcp/server.py"
SAMPLE = ROOT / "samples/CCPM sample English.mpo"
VERSION = "2025-11-25"


def request(i, method, params=None):
    msg = {"jsonrpc": "2.0", "method": method}
    if i is not None:
        msg["id"] = i
    if params is not None:
        msg["params"] = params
    return msg


def call(i, name, **kwargs):
    return request(i, "tools/call", {"name": name, "arguments": kwargs})


def handshake(version=VERSION):
    return [request(1, "initialize", {"protocolVersion": version, "capabilities": {},
                    "clientInfo": {"name": "fixture", "version": "1"}}),
            request(None, "notifications/initialized")]


def payload(reply):
    result = reply["result"]
    if result.get("isError"):
        raise AssertionError(result)
    return json.loads(result["content"][0]["text"])


class McpStdioTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.directory = Path(self.tmp.name)
        self.path = self.directory / "local project.mpo"
        shutil.copyfile(SAMPLE, self.path)

    def run_server(self, lines, project=None):
        raw = b"".join((x if isinstance(x, bytes) else json.dumps(x).encode()) + b"\n" for x in lines)
        return subprocess.run([sys.executable, "-I", "-B", str(SERVER), "--project",
                               str(self.path if project is None else project)],
                              input=raw, capture_output=True, cwd=self.directory, timeout=15)

    def exchange(self, lines):
        p = self.run_server(lines)
        self.assertEqual(p.returncode, 0, p.stderr)
        return [json.loads(line) for line in p.stdout.splitlines()]

    def test_lifecycle_no_unsolicited_output_and_only_read_tools(self):
        replies = self.exchange([request(0, "tools/list"), *handshake(),
                                 request(None, "notifications/cancelled", {"requestId": 999}),
                                 request(2, "ping"), request(3, "tools/list")])
        self.assertEqual([r["id"] for r in replies], [0, 1, 2, 3])
        self.assertEqual(replies[0]["error"]["code"], -32002)
        self.assertEqual(replies[1]["result"]["protocolVersion"], VERSION)
        self.assertEqual(replies[2]["result"], {})
        tools = replies[3]["result"]["tools"]
        self.assertEqual(sorted(t["name"] for t in tools),
                         ["list_dependencies", "list_resources", "list_tasks", "project_summary"])
        for t in tools:
            self.assertFalse(t["inputSchema"]["additionalProperties"])

    def test_saved_project_and_pages_are_not_recomputed_or_written(self):
        before = self.path.read_bytes()
        stamp = self.path.stat().st_mtime_ns
        replies = self.exchange([*handshake(), call(2, "project_summary"),
                                 call(3, "list_tasks", offset=0, limit=2),
                                 call(4, "list_tasks", offset=2, limit=100),
                                 call(5, "list_dependencies", limit=1),
                                 call(6, "list_resources"), call(7, "list_tasks", offset=11)])
        summary, first, second, edges, resources, end = map(payload, replies[1:])
        self.assertEqual((summary["name"], summary["start"], summary["finish"]),
                         ("CCPM Path Comparison Sample", "2026-08-24T08:00:00", "2027-02-15T17:00:00"))
        self.assertEqual([summary[k] for k in ("taskCount", "resourceCount", "dependencyCount")], [11, 0, 13])
        self.assertEqual(first["items"][0]["duration"], "PT144H0M0S")
        self.assertEqual(first["nextOffset"], 2)
        self.assertIsNone(second["nextOffset"])
        tasks = first["items"] + second["items"]
        expected = ["Requirements", "Architecture", "Implementation", "System Test", "Release",
                    "User Guide", "Training Preparation", "Operations Preparation", "Environment Setup",
                    "Integration Test", "Security Review"]
        self.assertEqual([(x["uid"], x["name"]) for x in tasks], list(enumerate(expected, 1)))
        self.assertEqual((edges["total"], edges["nextOffset"]), (13, 1))
        self.assertEqual([edges["items"][0][k] for k in ("predecessorUid", "successorUid", "type",
                                                          "linkLag", "lagFormat")], [1, 2, 1, 0, 7])
        self.assertEqual(resources, {"items": [], "nextOffset": None, "total": 0})
        self.assertEqual(end, {"items": [], "nextOffset": None, "total": 11})
        self.assertEqual(self.path.read_bytes(), before)
        self.assertEqual(self.path.stat().st_mtime_ns, stamp)
        self.assertEqual(list(self.directory.iterdir()), [self.path])

    def test_invalid_calls_are_local_and_do_not_prevent_subsequent_reads(self):
        other = self.directory / "other.mpo"
        other.write_bytes(b"must stay unchanged")
        invalid = [{"offset": -1}, {"limit": 0}, {"limit": 101}, {"limit": True}, {"offset": "1"},
                   {"path": str(other)}]
        replies = self.exchange([*handshake(), b"not-json", request(2, "unknown"),
                                 call(3, "delete_project"), *[call(i, "list_tasks", **args)
                                 for i, args in enumerate(invalid, 4)], call(20, "project_summary")])
        self.assertEqual([r["error"]["code"] for r in replies[1:4]], [-32700, -32601, -32602])
        for r in replies[4:-1]:
            self.assertTrue(r["result"]["isError"])
        self.assertEqual(payload(replies[-1])["taskCount"], 11)
        self.assertEqual(other.read_bytes(), b"must stay unchanged")

    def test_native_japanese_resources_and_wire_budget(self):
        other = ROOT / "samples/CCPM 進捗混在 うるう日.mpo"
        p = self.run_server([*handshake(), call(2, "list_resources")], other)
        self.assertEqual(p.returncode, 0, p.stderr)
        rows = payload(json.loads(p.stdout.splitlines()[-1]))["items"]
        self.assertEqual([(r["uid"], r["name"]) for r in rows], [(-65535, "Unassigned"), (1, "未割り当て")])
        p = self.run_server([*handshake(), b" " * (64 * 1024), request(3, "ping")])
        self.assertNotEqual(p.returncode, 0)
        replies = list(map(json.loads, p.stdout.splitlines()))
        self.assertEqual([r["id"] for r in replies], [1, None])
        self.assertEqual(replies[-1]["error"]["code"], -32600)

    def test_live_process_reads_only_the_startup_snapshot(self):
        with subprocess.Popen([sys.executable, "-I", "-B", str(SERVER), "--project", str(self.path)],
                              cwd=self.directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                              stderr=subprocess.PIPE) as proc, ThreadPoolExecutor(1) as pool:
            try:
                proc.stdin.write((json.dumps(handshake()[0]) + "\n").encode())
                proc.stdin.flush()
                response = json.loads(pool.submit(proc.stdout.readline).result(timeout=10))
                self.assertEqual(response["result"]["protocolVersion"], VERSION)
                self.path.write_bytes(b"replacement after handshake")
                remaining = [handshake()[1], call(2, "project_summary")]
                out, err = proc.communicate(b"".join((json.dumps(r) + "\n").encode() for r in remaining), timeout=10)
                self.assertEqual(proc.returncode, 0, err)
                self.assertEqual(payload(json.loads(out))["name"], "CCPM Path Comparison Sample")
                self.assertEqual(self.path.read_bytes(), b"replacement after handshake")
            finally:
                if proc.poll() is None:
                    proc.kill()
                    proc.wait(timeout=10)

    def test_external_predecessor_reference_is_metadata_not_an_input(self):
        neighbor = self.directory / "neighbor.mpo"
        shutil.copyfile(self.path, neighbor)
        fixture = self.directory / "linked.mpo"
        with zipfile.ZipFile(self.path) as original, zipfile.ZipFile(fixture, "w") as modified:
            xml = original.read("content.xml")
            r = ET.fromstring(xml)
            edge = r.find(".//{*}PredecessorLink")
            edge.find("{*}CrossProject").text = "1"
            ET.SubElement(edge, "{http://schemas.microsoft.com/project}CrossProjectName").text = str(neighbor)
            xml = ET.tostring(r, encoding="utf-8", xml_declaration=True)
            manifest = ET.fromstring(original.read("META-INF/manifest.xml"))
            manifest.set("projectSha256", hashlib.sha256(xml).hexdigest())
            for entry in original.infolist():
                data = {"content.xml": xml, "META-INF/manifest.xml": ET.tostring(manifest)}.get(entry.filename)
                modified.writestr(entry, original.read(entry) if data is None else data)
        # Additional observable oracle: an attempted Python open of THIS referenced
        # neighbor emits a marker even if the application subsequently swallows an exception.
        probe = """import os, runpy, sys
server, neighbor, project = sys.argv[1:]
def observe(event, args):
    if event == 'open' and isinstance(args[0], (str, bytes)) and os.path.abspath(args[0]) == neighbor:
        print('OPENED_REFERENCE', file=sys.stderr)
sys.addaudithook(observe)
sys.argv = [server, '--project', project]
runpy.run_path(server, run_name='__main__')
"""
        messages = [*handshake(), call(2, "list_dependencies", limit=1)]
        p = subprocess.run([sys.executable, "-I", "-B", "-c", probe, str(SERVER), str(neighbor), str(fixture)],
                           input=b"".join((json.dumps(r) + "\n").encode() for r in messages), cwd=self.directory,
                           capture_output=True, timeout=15)
        self.assertEqual(p.returncode, 0, p.stderr)
        edge = payload(json.loads(p.stdout.splitlines()[-1]))["items"][0]
        self.assertEqual((edge["predecessorUid"], edge["successorUid"], edge["crossProject"]), (1, 2, "1"))
        self.assertNotIn(b"OPENED_REFERENCE", p.stderr)
        self.assertNotIn(b"neighbor.mpo", p.stdout)

    def test_saved_name_whitespace_and_non_object_arguments(self):
        fixture = self.directory / "literal.mpo"
        with zipfile.ZipFile(self.path) as original, zipfile.ZipFile(fixture, "w") as modified:
            r = ET.fromstring(original.read("content.xml"))
            r.find("{*}Name").text = "  literal project  "
            r.find("{*}Tasks/{*}Task/{*}Name").text = "  literal task  "
            xml = ET.tostring(r, encoding="utf-8", xml_declaration=True)
            manifest = ET.fromstring(original.read("META-INF/manifest.xml"))
            manifest.set("projectSha256", hashlib.sha256(xml).hexdigest())
            for entry in original.infolist():
                data = {"content.xml": xml, "META-INF/manifest.xml": ET.tostring(manifest)}.get(entry.filename)
                modified.writestr(entry, original.read(entry) if data is None else data)
        p = self.run_server([*handshake(),
                             request(2, "tools/call", {"name": "list_tasks", "arguments": []}),
                             request(3, "tools/call", {"name": "project_summary", "arguments": None}),
                             call(4, "project_summary"), call(5, "list_tasks", limit=1)], fixture)
        self.assertEqual(p.returncode, 0, p.stderr)
        results = list(map(json.loads, p.stdout.splitlines()))
        self.assertEqual([r["error"]["code"] for r in results[1:3]], [-32602, -32602])
        self.assertEqual(payload(results[3])["name"], "  literal project  ")
        self.assertEqual(payload(results[4])["items"][0]["name"], "  literal task  ")

    def test_rate_budget_is_deterministic_and_recovers(self):
        # Use the real Session and saved source, without wall-clock sleeps.
        ns = runpy.run_path(str(SERVER))
        instant = [0.0]
        session = ns["Session"](ns["load"](self.path), clock=lambda: instant[0])
        for item in handshake():
            session.dispatch(item)
        for i in range(256):
            message = request(i, "tools/list") if i % 2 else call(i, "project_summary")
            self.assertIn("result", session.dispatch(message))
        self.assertEqual(session.dispatch(call(257, "project_summary"))["error"]["code"], -32000)
        self.assertEqual(session.dispatch(request(258, "ping"))["result"], {})
        instant[0] += 1.0
        for i in range(120):
            self.assertIn("result", session.dispatch(request(i, "tools/list")))
        self.assertEqual(session.dispatch(request(259, "tools/list"))["error"]["code"], -32000)
        instant[0] += 10.0
        self.assertIn("result", session.dispatch(call(260, "project_summary")))

    def test_protected_manual_cost_profile_only_exposes_saved_snapshot(self):
        marker_path = "microproject/manual-actual-costs-v1"
        marker = b"manual-actual-costs:1\n"
        for variant in ("valid", "missing", "bad-digest", "legacy-marker"):
            with self.subTest(variant=variant):
                fixture = self.directory / (variant + ".mpo")
                with zipfile.ZipFile(self.path) as original, zipfile.ZipFile(fixture, "w") as modified:
                    manifest = ET.fromstring(original.read("META-INF/manifest.xml"))
                    manifest.set("formatVersion", "2.0" if variant == "legacy-marker" else "4.0")
                    if variant != "missing":
                        ET.SubElement(manifest, "entry", path=marker_path,
                                      sha256="0" * 64 if variant == "bad-digest" else hashlib.sha256(marker).hexdigest())
                        modified.writestr(marker_path, marker)
                    for entry in original.infolist():
                        data = ET.tostring(manifest) if entry.filename == "META-INF/manifest.xml" else original.read(entry)
                        modified.writestr(entry, data)
                before = fixture.read_bytes()
                result = self.run_server([*handshake(), call(2, "project_summary")], fixture)
                if variant == "valid":
                    self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertEqual(payload(json.loads(result.stdout.splitlines()[-1]))["taskCount"], 11)
                else:
                    self.assertNotEqual(result.returncode, 0)
                    self.assertEqual(result.stdout, b"")
                self.assertEqual(fixture.read_bytes(), before)

    def test_invalid_snapshot_rejected_before_serving(self):
        corrupted = self.directory / "changed.mpo"
        with zipfile.ZipFile(self.path) as original, zipfile.ZipFile(corrupted, "w") as changed:
            for entry in original.infolist():
                b = original.read(entry)
                changed.writestr(entry, b.replace(b"Requirements", b"Replacement") if entry.filename == "content.xml" else b)
        bad = self.directory / "plain.mpo"
        bad.write_text("not a project", encoding="utf-8")
        for path in (corrupted, bad, self.directory / "absent.mpo"):
            with self.subTest(path=path.name):
                p = self.run_server(handshake(), path)
                self.assertNotEqual(p.returncode, 0)
                self.assertEqual(p.stdout, b"")
                self.assertTrue(p.stderr)


if __name__ == "__main__":
    unittest.main()
