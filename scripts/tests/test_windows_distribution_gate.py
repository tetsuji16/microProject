"""Keep installed-distribution verification tied to the bytes promoted for release."""

import re
import unittest
from pathlib import Path


class WindowsDistributionGateTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        root = Path(__file__).resolve().parents[2]
        workflow = (root / ".github/workflows/release-and-pages.yml").read_text(encoding="utf-8")
        cls.windows_job = cls.job(workflow, "windows-release")
        cls.publish_job = cls.job(workflow, "release")

    @staticmethod
    def job(workflow, name):
        return re.search(rf"(?ms)^  {name}:\n(.*?)(?=^  [a-z-]+:\n|\Z)", workflow).group(1)

    @staticmethod
    def step(job, name):
        return re.search(rf"(?ms)^      - name: {name}\n(.*?)(?=^      - (?:name:|uses:)|\Z)", job).group(1)

    def test_stable_install_uses_staged_bytes_and_expected_digest_from_packaging_step(self):
        package = self.step(self.windows_job, "Build, package, and verify")
        check = self.step(self.windows_job, "Verify the exact staged Windows distribution")
        self.assertIn("CANDIDATE_SHA: ${{ github.sha }}", package)
        self.assertIn("$head -cne $env:CANDIDATE_SHA", package)
        for key in ("source_sha", "msi_sha256", "zip_sha256"):
            self.assertRegex(package, rf'"{key}=.*" >> \$env:GITHUB_OUTPUT')
            self.assertIn(f"${{{{ steps.package.outputs.{key} }}}}", check)
        self.assertIn("if: ${{ steps.version.outputs.prerelease != 'true' }}", check)
        self.assertIn("Join-Path 'windows-assets' 'microProject-latest.msi'", check)
        self.assertIn("Join-Path 'windows-assets' 'microProject-latest-app-image.zip'", check)
        # Only arguments on the executable's continued command line count. A comment or
        # another step mentioning the case must not stand in for selecting it on the MSI.
        call = re.search(r"(?m)^[ \t]*\.\\\.github\\scripts\\test-windows-candidate-packages\.ps1\b"
                         r"(?:[^\r\n]*`\r?\n)*[^\r\n]*", check)
        self.assertIsNotNone(call, "Missing installed-distribution verifier invocation")
        args = re.sub(r"`\r?\n[ \t]*", " ", call.group()).split("#", 1)[0]
        self.assertIn("-DistributionMsiPath $msi -ExpectedMsiSha256 $env:DISTRIBUTION_MSI_SHA256", args)
        self.assertIn("-RequireCanonicalAutoRecovery", args.split(),
                      "The distributed MSI must exercise recovery followed by a fresh reopen")
        self.assertIn("-RequireBackwardPlan", args.split(),
                      "The distributed MSI must exercise the backward-scheduled plan")
        self.assertLess(check.index("$zipHash -cne $env:DISTRIBUTION_ZIP_SHA256"),
                        check.index("test-windows-candidate-packages.ps1"))
        self.assertIn("Staged packages no longer match the verified release build", check)
        names = ["Build, package, and verify", "Stage release assets", "Verify the exact staged Windows distribution",
                 "Upload installed distribution evidence", "Upload Windows package artifact"]
        positions = [self.windows_job.index(f"- name: {name}") for name in names]
        self.assertEqual(positions, sorted(positions))
        self.assertNotIn("always()", self.step(self.windows_job, "Upload Windows package artifact"))
        evidence = self.step(self.windows_job, "Upload installed distribution evidence")
        self.assertIn("always()", evidence)
        self.assertIn("${{ runner.temp }}/windows-distribution-evidence/", evidence)
        self.assertNotIn("windows-assets", evidence)

    def test_publisher_rehashes_final_assets_against_build_before_release(self):
        self.assertIn("needs.windows-release.result == 'success'", self.publish_job)
        check = self.step(self.publish_job, "Verify Windows package bytes before publication")
        self.assertIn("$env:CANDIDATE_SHA -cne $env:GITHUB_SHA", check)
        self.assertIn("Join-Path 'release-assets' $package[0].Name", check)
        self.assertIn("Get-FileHash -LiteralPath $final -Algorithm SHA256", check)
        for key in ("source_sha", "msi_sha256", "zip_sha256"):
            self.assertIn(f"${{{{ needs.windows-release.outputs.{key} }}}}", check)
        self.assertLess(self.publish_job.index("Stage release assets"), self.publish_job.index(check))
        self.assertLess(self.publish_job.index(check), self.publish_job.index("Create GitHub release"))


if __name__ == "__main__":
    unittest.main()
