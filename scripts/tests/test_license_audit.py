import unittest
from unittest.mock import patch
from scripts.license_audit import tree_hashes

from scripts.license_audit import keep_reviewed_rows, old_candidates, path_differences, strip_header, update_paths
from scripts.audit.openproj_java25_inventory import current_path


class LicenseAuditMappingTest(unittest.TestCase):
	def test_microproject_source_path_maps_to_openproj_package(self):
		candidates = old_candidates(
			"modules/microproject_core/src/main/java/com/microproject/model/task/Task.java"
		)
		self.assertIn("openproj_core/src/com/projity/pm/task/Task.java", candidates)

	def test_tree_paths_are_not_git_quoted_or_split_on_tabs(self):
		name = "modules/日本語\tfixture.txt"
		with patch("scripts.license_audit.git_bytes", return_value=b"100644 blob abcd\t" + name.encode() + b"\0") as git:
			self.assertEqual({name: "abcd"}, tree_hashes("HEAD"))
		git.assert_called_once_with("ls-tree", "-r", "-z", "HEAD")

	@staticmethod
	def _row(path, **values):
		row = {"current_path": path, "module": "m", "kind": "other", "current_ref": "HEAD", "current_sha256": "new",
			"first_commit": "REVIEW_REQUIRED", "introduced_by": "REVIEW_REQUIRED", "license": "REVIEW_REQUIRED", "reviewer": ""}
		return {**row, **values}

	def test_regenerating_keeps_what_a_person_recorded(self):
		recorded = [self._row("modules/a", current_sha256="old", introduced_by="upstream", license="LGPL-2.1"),
			self._row("modules/b", current_sha256="old", license="CPAL-1.0")]
		kept, generated = keep_reviewed_rows([self._row("modules/a"), self._row("modules/b")], recorded)
		self.assertEqual(("upstream", "LGPL-2.1", "new"),
			(kept["introduced_by"], kept["license"], kept["current_sha256"]))
		self.assertEqual("REVIEW_REQUIRED", generated["license"])

	def test_check_reports_missing_and_stale_paths(self):
		recorded = [self._row("modules/kept"), self._row("modules/gone")]
		self.assertEqual(["not listed: modules/new", "no longer tracked: modules/gone"],
			path_differences({"modules/kept", "modules/new"}, recorded))
		self.assertEqual([], path_differences({"modules/kept", "modules/gone"}, recorded))

	def test_updating_paths_changes_only_new_and_removed_files(self):
		recorded = [self._row("modules/changed", current_sha256="old", license="CPAL-1.0"), self._row("modules/gone")]
		rows = update_paths([self._row("modules/changed"), self._row("modules/new")], recorded)
		self.assertEqual([recorded[0], self._row("modules/new")], rows)
		self.assertEqual([], path_differences({"modules/changed", "modules/new"}, rows))

	def test_a_check_of_one_folder_ignores_the_others(self):
		recorded = [self._row("modules/contrib/listed"), self._row("modules/contrib/gone"), self._row("modules/ui/gone")]
		tracked = {"modules/contrib/listed", "modules/contrib/new", "modules/ui/new"}
		self.assertEqual(["not listed: modules/contrib/new", "no longer tracked: modules/contrib/gone"],
			path_differences(tracked, recorded, "modules/contrib/"))
		self.assertEqual(4, len(path_differences(tracked, recorded)))

	def test_microproject_package_normalization_matches_legacy_package(self):
		self.assertEqual(
			strip_header("package com.microproject.pm; class Task {}"),
			strip_header("package com.projity.pm; class Task {}"),
		)

	def test_inventory_keeps_current_microproject_path(self):
		path = "modules/microproject_core/src/main/java/com/microproject/model/task/Task.java"
		self.assertEqual(current_path(path), path)


if __name__ == "__main__":
	unittest.main()
