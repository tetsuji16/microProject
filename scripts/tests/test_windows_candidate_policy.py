import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class WindowsCandidatePolicyTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.workflow = (ROOT / ".github/workflows/windows-candidate.yml").read_text(encoding="utf-8")
        cls.release = (ROOT / ".github/workflows/release-and-pages.yml").read_text(encoding="utf-8")
        cls.smoke = (ROOT / ".github/scripts/test-windows-candidate-packages.ps1").read_text(encoding="utf-8")
        cls.ownership = (ROOT / ".github/scripts/windows-candidate-window-ownership.ps1").read_text(encoding="utf-8")

    def test_candidate_is_opt_in_read_only_and_checks_out_the_exact_pull_head(self):
        events = re.search(r"(?ms)^on:\n(.*?)^permissions:", self.workflow).group(1)
        self.assertEqual(re.findall(r"(?m)^  (\w+):", events), ["pull_request"])
        permissions = re.search(r"(?ms)^permissions:\n(.*?)^concurrency:", self.workflow).group(1)
        self.assertEqual(permissions.strip(), "contents: read")
        self.assertIn("head.repo.full_name == github.repository", self.workflow)
        self.assertIn("head.ref, 'qa/windows-candidate-'", self.workflow)
        self.assertIn("ref: ${{ github.event.pull_request.head.sha }}", self.workflow)
        self.assertIn("$head -cne $env:CANDIDATE_SHA", self.workflow)
        self.assertIn("persist-credentials: false", self.workflow)
        self.assertIn("cancel-in-progress: true", self.workflow)
        self.assertNotRegex(self.workflow, r"pull_request_target|workflow_dispatch|secrets\.|gh release|upload-pages")

    def test_candidate_uses_the_existing_release_package_tasks_and_same_toolchain(self):
        fixed_wix = re.findall(r"(?m)^\s*((?:dotnet tool install --global wix|wix extension add --global) .+)$", self.release)
        self.assertTrue(fixed_wix)
        for instruction in fixed_wix:
            self.assertIn(instruction, self.workflow)
        self.assertIn("java-version: '25'", self.workflow)
        release_tasks = re.search(r"(?m)^\s*\.\\gradlew\.bat clean build (.*) verifyPackagedFileImports", self.release).group(1)
        self.assertTrue({"packageWindowsMsi", "packageWindowsZip"}.issubset(release_tasks.split()))
        self.assertIn(r".\gradlew.bat clean packageWindowsMsi packageWindowsZip ", self.workflow)
        self.assertNotRegex(self.workflow, r"(?i)jpackage\.exe|publishWindows|packageWindowsExe|MSIX")

    def test_machine_install_is_disposable_and_distinguished_from_portable_launch(self):
        self.assertIn("$env:RUNNER_ENVIRONMENT -ne 'github-hosted'", self.smoke)
        self.assertIn("'RelatedProducts' GetProperty", self.smoke)
        self.assertIn("""Invoke-MsiExec @('/i', $msi.FullName, "INSTALLDIR=$installed")""", self.smoke)
        self.assertIn("""Invoke-MsiExec @('/x', $productCode)""", self.smoke)
        self.assertIn("'InstallLocation'", self.smoke)
        self.assertLess(self.smoke.index("Test-CandidateInstallLocation $cleanupLocation $installed"),
                        self.smoke.index("""Invoke-MsiExec @('/x', $productCode)"""))
        self.assertIn("Invoke-PackagedLaunch $route $installed", self.smoke)
        self.assertIn("$route = \"msi-installed-$case-$phase\"", self.smoke)
        self.assertIn("Expand-Archive -LiteralPath $zip.FullName -DestinationPath $portable", self.smoke)
        self.assertIn("Invoke-PackagedLaunch 'portable-zip' $portable", self.smoke)
        self.assertIn("--launch-only", self.smoke)
        self.assertIn("relaunch, reopen) + portable ZIP startup", self.smoke)

    def test_process_window_requires_owned_exact_binary_ancestry_and_evidence(self):
        self.assertIn("test-windows-candidate-window-ownership.ps1", self.workflow)
        self.assertIn("Select-CandidateProcessRows $launcherId $launcherStart $executable", self.smoke)
        self.assertIn("ProcessId = $launcherId OR ParentProcessId = $launcherId", self.smoke)
        self.assertIn("$row.ParentProcessId -eq $LauncherId", self.ownership)
        self.assertIn("$row.ExecutablePath -ieq $Executable", self.ownership)
        self.assertIn("Test-CandidateProcessBirth", self.ownership)
        self.assertIn("$Handle -ne [IntPtr]::Zero", self.ownership)
        self.assertIn("AddSeconds(55)", self.smoke)
        self.assertIn("[DateTime]::UtcNow -lt $deadline", self.smoke)
        self.assertIn('throw "$Route did not create the microProject window."', self.smoke)
        self.assertNotRegex(self.smoke, r"(?i)Get-Process[\t ]+-Name|Stop-Process[\t ]+-Name")

    def test_jst_is_set_only_after_disposable_runner_guard_and_recorded(self):
        guard = self.smoke.index("Run this smoke only on a disposable GitHub-hosted Windows x64 runner.")
        set_zone = self.smoke.index("/s 'Tokyo Standard Time'")
        self.assertLess(guard, set_zone)
        self.assertIn("[TimeZoneInfo]::Local.Id -cne 'Tokyo Standard Time'", self.smoke)
        self.assertIn("windowsTimeZone = [TimeZoneInfo]::Local.Id", self.smoke)

    def test_artifact_is_short_lived_evidence_not_installer_distribution(self):
        upload = self.workflow.split("- name: Upload candidate evidence only", 1)[1]
        self.assertIn("path: ${{ runner.temp }}/windows-candidate-evidence/", upload)
        self.assertIn("retention-days: 7", upload)
        self.assertNotRegex(upload, r"\.msi|\.zip|docs/downloads")


if __name__ == "__main__":
    unittest.main()
