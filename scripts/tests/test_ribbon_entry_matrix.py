# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
import sys
from pathlib import Path
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from ribbon_entry_matrix import MENU, matrix, read_properties


class RibbonEntryMatrixTest(unittest.TestCase):
    def setUp(self):
        self.props = read_properties(MENU)

    def test_all_static_entries_and_shared_routes(self):
        data = matrix(self.props, {})
        by_id = {row["command"]: row for row in data["commands"]}
        self.assertEqual(len(by_id), len(data["commands"]))
        self.assertEqual(len(data["backstage_pages"]), data["counts"]["backstage_pages"])
        for row in by_id.values():
            self.assertTrue(row["action"], row["command"])
            for child in set(row["popup_entries"]) - {"-"}:
                self.assertIn(row["command"], [p.get("parent") for p in by_id[child]["routes"]])
        self.assertEqual("splitButton", by_id["RibbonGantt"]["control_kind"])
        self.assertEqual("EXCLUSIVE_VIEW", by_id["RibbonGantt"]["activation"])
        self.assertEqual("TOGGLE_STATE", by_id["RibbonDetails"]["activation"])
        self.assertEqual("runtime/content-specific", by_id["RibbonReportRecent"]["popup_source"])
        self.assertIn("backstage", {r["route"] for r in by_id["RibbonOpenProject"]["routes"]})
        self.assertIn("quick-access", {r["route"] for r in by_id["RibbonTopBarUndo"]["routes"]})
        self.assertTrue(all(status.startswith("not attested") for row in by_id.values()
                            for status in row["verification"].values()))

    def test_unrecognized_new_control_and_unmapped_entry_fail_closed(self):
        self.props["RibbonGantt.control"] = "unclassified"
        with self.assertRaisesRegex(ValueError, "Unknown control .* RibbonGantt"):
            matrix(self.props, {})
        self.props["RibbonGantt.control"] = "splitButton"
        self.props["RibbonGantt.items"] += " RibbonUnknown"
        with self.assertRaisesRegex(ValueError, "Unmapped command: RibbonUnknown"):
            matrix(self.props, {})
