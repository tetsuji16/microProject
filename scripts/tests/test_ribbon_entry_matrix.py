# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
import sys
from pathlib import Path
import unittest
from tempfile import TemporaryDirectory

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from ribbon_entry_matrix import CASES, MENU, matrix, read_cases, read_properties


class RibbonEntryMatrixTest(unittest.TestCase):
    def setUp(self):
        self.props = read_properties(MENU)

    def test_all_static_entries_and_shared_routes(self):
        data = matrix(self.props, read_cases(CASES))
        by_id = {row["command"]: row for row in data["commands"]}
        self.assertEqual(len(by_id), len(data["commands"]))
        self.assertEqual(len(data["backstage_pages"]), data["counts"]["backstage_pages"])
        for row in by_id.values():
            self.assertTrue(row["action"], row["command"])
            for child in set(row["popup_entries"]) - {"-"}:
                self.assertIn(row["command"], [p.get("parent") for p in by_id[child]["routes"]])
        gantt = by_id["RibbonGantt"]
        self.assertTrue(any(p.get("placement") == "RibbonGantt.TOP" and p.get("position") == 1
                            for p in gantt["routes"]))
        self.assertTrue(by_id["RibbonOpenProject"]["domain_case"]["oracle"])
        self.assertEqual("splitButton", by_id["RibbonGantt"]["control_kind"])
        self.assertEqual("EXCLUSIVE_VIEW", by_id["RibbonGantt"]["activation"])
        self.assertEqual("TOGGLE_STATE", by_id["RibbonDetails"]["activation"])
        self.assertEqual("runtime/content-specific", by_id["RibbonReportRecent"]["popup_source"])
        self.assertIn("backstage", {r["route"] for r in by_id["RibbonOpenProject"]["routes"]})
        self.assertIn("quick-access", {r["route"] for r in by_id["RibbonTopBarUndo"]["routes"]})
        self.assertTrue(all(status.startswith("not attested") for row in by_id.values()
                            for status in row["verification"].values()))

    def test_properties_rejects_unsupported_java_grammar_instead_of_dropping_lines(self):
        with TemporaryDirectory() as directory:
            path = Path(directory) / "manifest.properties"
            for contents in ("StandardRibbon: Tab", "StandardRibbon Tab", r"Standard\Ribbon=Tab",
                             "StandardRibbon=Tab " + chr(92)):
                with self.subTest(contents=contents):
                    path.write_text(contents, encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, "Unsupported properties syntax"):
                        read_properties(path)
            path.write_text("StandardRibbon=Tab " + chr(92) + "\n  NextTab", encoding="utf-8")
            self.assertEqual({"StandardRibbon": "Tab NextTab"}, read_properties(path))

    def test_documented_case_mapping_uses_an_independent_fixture(self):
        with TemporaryDirectory() as directory:
            docs = Path(directory) / "cases.md"
            docs.write_text("| RibbonGantt | Select Gantt | Gantt view is visible |\n", encoding="utf-8")
            self.assertEqual({"RibbonGantt": {"scenario": "Select Gantt",
                              "oracle": "Gantt view is visible"}}, read_cases(docs))

    def test_unrecognized_new_control_and_unmapped_entry_fail_closed(self):
        self.props["RibbonGantt.control"] = "unclassified"
        with self.assertRaisesRegex(ValueError, "Unknown control .* RibbonGantt"):
            matrix(self.props, {})
        self.props["RibbonGantt.control"] = "splitButton"
        self.props["RibbonGantt.items"] += " RibbonUnknown"
        with self.assertRaisesRegex(ValueError, "Unmapped command: RibbonUnknown"):
            matrix(self.props, {})
