import io
import plistlib
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "scripts"))

import check_macos_document_types as checker  # noqa: E402

# Keys of the Info.plist in the published v0.1.0.1345 macOS ZIP, which declared no documents.
PUBLISHED_WITHOUT_DOCUMENTS = {
	"CFBundleExecutable": "microProject",
	"CFBundleIdentifier": "com.microproject.ui.app",
	"CFBundleName": "microProject",
	"CFBundlePackageType": "APPL",
	"CFBundleShortVersionString": "1.1.0",
	"CFBundleVersion": "1.1.0",
}


def with_mpo_document(**overrides):
	info = dict(PUBLISHED_WITHOUT_DOCUMENTS)
	info["CFBundleDocumentTypes"] = [{
		"CFBundleTypeName": "microProject Open Project",
		"CFBundleTypeRole": "Editor",
		"LSHandlerRank": "Owner",
		"LSItemContentTypes": ["com.microproject.ui.app.mpo"],
	}]
	info["UTExportedTypeDeclarations"] = [{
		"UTTypeIdentifier": "com.microproject.ui.app.mpo",
		"UTTypeDescription": "microProject Open Project",
		"UTTypeConformsTo": ["public.data"],
		"UTTypeTagSpecification": {
			"public.filename-extension": ["mpo"],
			"public.mime-type": ["application/vnd.microproject.openproject"],
		},
	}]
	info.update(overrides)
	return info


class CheckMacosDocumentTypesTest(unittest.TestCase):
	def test_published_app_without_document_types_fails(self):
		problems = checker.check(PUBLISHED_WITHOUT_DOCUMENTS)
		self.assertIn("CFBundleDocumentTypes is missing", problems)

	def test_mpo_declaration_through_exported_type_passes(self):
		self.assertEqual([], checker.check(with_mpo_document()))

	def test_mpo_declaration_by_extension_list_passes(self):
		info = dict(PUBLISHED_WITHOUT_DOCUMENTS)
		info["CFBundleDocumentTypes"] = [{"CFBundleTypeExtensions": ["MPO"]}]
		self.assertEqual([], checker.check(info))

	def test_other_extensions_are_rejected(self):
		info = with_mpo_document()
		info["CFBundleDocumentTypes"].append({"CFBundleTypeExtensions": ["mpp"]})
		problems = checker.check(info)
		self.assertTrue(any("expected ['mpo']" in problem for problem in problems), problems)

	def test_changed_bundle_identifier_is_rejected(self):
		problems = checker.check(with_mpo_document(CFBundleIdentifier="com.example.other"))
		self.assertTrue(any("CFBundleIdentifier" in problem for problem in problems), problems)

	def test_reads_app_directory_and_zip_without_changing_them(self):
		payload = plistlib.dumps(with_mpo_document())
		with tempfile.TemporaryDirectory() as directory:
			root = Path(directory)
			plist = root / "microProject.app" / "Contents" / "Info.plist"
			plist.parent.mkdir(parents=True)
			plist.write_bytes(payload)
			archive = root / "microProject.zip"
			with zipfile.ZipFile(archive, "w") as stream:
				stream.writestr(checker.INFO_PLIST, payload)
			before = archive.read_bytes()
			output = io.StringIO()
			stdout = sys.stdout
			sys.stdout = output
			try:
				self.assertEqual(0, checker.main([str(root / "microProject.app"), str(archive)]))
			finally:
				sys.stdout = stdout
			self.assertEqual(before, archive.read_bytes())
			self.assertEqual(payload, plist.read_bytes())
			self.assertIn("sha256=", output.getvalue())

	def test_release_and_pull_request_package_mpo_document_types(self):
		release = (REPO_ROOT / ".github" / "workflows" / "release-and-pages.yml").read_text(encoding="utf-8")
		build = (REPO_ROOT / ".github" / "workflows" / "build.yml").read_text(encoding="utf-8")
		option = "--file-associations packaging/macos/file-associations/mpo.properties"
		for workflow in (release, build):
			self.assertIn(option, workflow)
			self.assertIn("python3 scripts/check_macos_document_types.py", workflow)
		# Only the macOS package declares documents; the Linux app image stays unchanged.
		linux = release.split("- name: Package Linux app image", 1)[1].split("- name: Package macOS app image", 1)[0]
		self.assertNotIn("--file-associations", linux)
		properties = (REPO_ROOT / "packaging" / "macos" / "file-associations" / "mpo.properties").read_text(encoding="utf-8")
		self.assertIn("extension=mpo", properties.splitlines())
		self.assertNotIn("mac-package-identifier", release)


if __name__ == "__main__":
	unittest.main()
