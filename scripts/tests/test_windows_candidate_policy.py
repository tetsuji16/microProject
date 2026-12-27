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

    def test_native_association_is_opt_in_and_uses_the_shell_not_explicit_launcher(self):
        self.assertIn("contains(github.event.pull_request.body, '<!-- native-mpo-association:2141 -->')", self.workflow)
        self.assertIn("if ($env:NATIVE_MPO_ASSOCIATION -ceq 'true')", self.workflow)
        self.assertIn("[Parameter(ParameterSetName = 'RebuiltCandidate')][switch] $VerifyNativeMpoAssociation", self.smoke)
        install = self.smoke.index("ConvertTo-Json | Set-Content -LiteralPath (Join-Path $evidence 'msi-registration.json')")
        route = self.smoke.index("Invoke-NativeMpoAssociation $installed", install)
        self.assertLess(route, self.smoke.index("foreach ($case in $caseOrder)", route))
        native = (ROOT / ".github/scripts/windows-candidate-native-mpo.ps1").read_text(encoding="utf-8")
        self.assertIn("AssocQueryStringW(0x120, 2, \".mpo\", \"open\"", native)
        self.assertIn("GetFullPath($handler) -ine $exe", native)
        self.assertIn("[Diagnostics.ProcessStartInfo]::new($inputFile)", native)
        self.assertIn("$start.UseShellExecute = $true", native)
        self.assertIn("$start.Verb = 'open'", native)
        self.assertNotIn("ArgumentList.Add", native)
        self.assertIn("Test-CandidateProcessBirth", native)
        self.assertIn("Select-CandidateProcessRows", native)
        self.assertIn("$result.pid -ne $windowProcess.Id", native)
        self.assertIn("Assert-JourneyNormalExit", native)
        self.assertIn("$proof.afterSha256 -cne $beforeHash", native)
        self.assertIn("$proof.afterLastWriteUtc -cne $beforeTime", native)
        self.assertIn("if ($ownsLauncher -and -not $launcher.HasExited)", native)
        self.assertNotRegex(native, r"(?i)Set-ItemProperty|New-ItemProperty|reg\s+add")
        probe = (ROOT / ".github/scripts/legacy-mpo-probe/LegacyMpoProbe.java").read_text(encoding="utf-8")
        self.assertIn("case \"observe-association\" -> observeAssociation", probe)
        self.assertIn("Files.isSameFile(expected, Path.of(bound))", probe)
        self.assertIn("sheet.getVisibleRect().intersects(sheet.getCellRect", probe)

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

    def test_distribution_verifies_before_install_and_keeps_current_and_legacy_evidence_separate(self):
        self.assertIn("test-windows-candidate-msi-identity.ps1", self.workflow)
        self.assertNotIn("DistributionMsiPath", self.workflow, "a freshly rebuilt PR MSI is not distribution proof")
        pin = self.smoke.index("Invoke-WithCandidateMsi -Mode $mode")
        self.assertLess(self.smoke.index("Run this smoke only on a disposable"), pin)
        self.assertLess(pin, self.smoke.index("/s 'Tokyo Standard Time'"))
        self.assertLess(pin, self.smoke.index("Invoke-InstallerMember $installer 'OpenDatabase'"))
        self.assertLess(pin, self.smoke.index("Invoke-MsiExec @('/i'"))
        self.assertIn("msiSha256 = $identity.observedMsiSha256", self.smoke)
        self.assertIn("expectedMsiSha256 = $identity.expectedMsiSha256", self.smoke)
        self.assertIn("msiIdentityMode = $identity.mode", self.smoke)
        # Both rebuilt and byte-pinned installers must exercise the isolated legacy copy.
        cases = self.smoke.index("$caseOrder = @('legacy', 'new')")
        self.assertNotIn("deferred-not-run", self.smoke)
        self.assertNotIn("$caseOrder = @('new')", self.smoke)
        self.assertLess(cases, self.smoke.index("Copy-Item -LiteralPath $fixtureSource"))
        self.assertIn("Get-FileHash -LiteralPath $legacyFixture -Algorithm SHA256", self.smoke)
        self.assertIn("$journeyArguments.LegacySourcePath = $legacyFixture", self.smoke)
        self.assertIn("foreach ($case in $caseOrder)", self.smoke)
        self.assertIn("mpoJourneyCases = $caseOrder", self.smoke)
        self.assertLess(self.smoke.index("if (-not $first.windowExitedBeforeCleanup"), self.smoke.index("journey-$case-restart.json"))

    def test_saved_mpo_checks_use_an_independent_current_writer_expectation(self):
        # Fail when the approved current format changes, even if the obsolete
        # value remains the same before and after reopening the saved file.
        expected = (ROOT / ".github/scripts/installed-journey-expectations.ps1").read_text(encoding="utf-8")
        pinned = re.search(r"(?m)^\$ExpectedSavedMpoFormatVersion = '(\d+\.\d+)'$", expected).group(1)
        exchange = ROOT / "modules/microproject_exchange/src/main/java/com/microproject/exchange"
        version = (exchange / "MpoFormatVersion.java").read_text(encoding="utf-8")
        current = re.search(r"CURRENT = new MpoFormatVersion\((\d+), (\d+)\)", version)
        self.assertEqual(pinned, ".".join(current.groups()))
        journey = (ROOT / ".github/scripts/invoke-installed-journey.ps1").read_text(encoding="utf-8")
        self.assertCountEqual(re.findall(
            r"Add-Check '([^']+)' \$ExpectedSavedMpoFormatVersion \$meta\.formatVersion", journey), [
            "saved copy MPO format version", "reopened saved copy MPO format version",
            "saved new project MPO format version", "reopened saved new project MPO format version",
            "backward copy MPO format version", "reopened backward copy MPO format version"])

        manifest_checks = re.findall(r"Add-Check '([^']+)' \$ExpectedSavedMpoFormatVersion \$meta\.manifestFormatVersion", journey)
        self.assertCountEqual(manifest_checks, ["saved copy manifest format version", "reopened saved copy manifest format version",
                                               "saved new project manifest format version", "reopened saved new project manifest format version",
                                               "backward copy manifest format version", "reopened backward copy manifest format version"])

    def test_backward_plan_is_written_from_the_checked_zip_and_checked_against_fixed_values(self):
        self.assertIn("RequireBackwardPlan = $true", self.workflow)
        checked = self.smoke.index("throw 'Portable ZIP bytes do not match the independently pinned SHA-256.'")
        writer = self.smoke.index("BackwardAnchorFixture $backwardFixture", checked)
        self.assertLess(self.smoke.index("throw 'The portable ZIP does not hold exactly one UI JAR from this build.'", checked), writer)
        self.assertLess(writer, self.smoke.index("$caseOrder += 'backward'"))
        journey = (ROOT / ".github/scripts/invoke-installed-journey.ps1").read_text(encoding="utf-8")
        reopened = journey.split("Add-BackwardHash 'after fresh-process recalculation'", 1)[1].split("elseif ($Case -eq 'legacy')", 1)[0]
        for check in ("Test-BackwardStandardMspdi $openPath", "Test-BackwardDirectionChange $openPath"):
            self.assertIn(check, reopened)
        expected = (ROOT / ".github/scripts/installed-journey-expectations.ps1").read_text(encoding="utf-8")
        plan = re.search(r"(?ms)^\$BackwardForwardPlan = @\(\n(.*?)^\)", expected).group(1)
        self.assertEqual(re.findall(r"start = '2030-06-17T(\d\d):00:00'; finish = '2030-06-17T(\d\d):00:00'", plan),
                         [("08", "10"), ("10", "12"), ("08", "10")])
        self.assertIn("$BackwardStandardMspdiFinish = '2030-08-07T17:00:00'", expected)

    def test_probe_calls_only_methods_and_fields_the_application_still_has(self):
        # The probe reaches the installed application by reflection, so the compiler cannot
        # notice a removed method. Without this, only a Windows release run would. It looks for
        # the names only: a member that moved to another class still needs the Windows run.
        probe = (ROOT / ".github/scripts/legacy-mpo-probe/LegacyMpoProbe.java").read_text(encoding="utf-8")
        body = re.sub(r"//[^\n]*", "", probe)
        names = set()
        for start in re.finditer(r"\b(?:call|hasMethod|declaredField)\(", body):
            # The first string literal at this call's own nesting depth is the member name.
            depth, index = 1, start.end()
            while index < len(body) and depth:
                character = body[index]
                if character == '"':
                    end = body.index('"', index + 1)
                    if depth == 1:
                        names.add(body[index + 1:end])
                        break
                    index = end
                depth += {"(": 1, ")": -1}.get(character, 0)
                index += 1
        names.update(re.findall(r'\bget(?:Declared)?(?:Method|Field)\("(\w+)"', body))
        self.assertGreater(len(names), 40)
        sources = "\n".join(path.read_text(encoding="utf-8", errors="replace")
                            for path in sorted((ROOT / "modules").glob("*/src/main/java/**/*.java")))
        declared = set(re.findall(r"\b\w+\b", sources))
        jdk = {"getUI"}
        self.assertEqual([], sorted(names - declared - jdk))
        types = set(re.findall(r'"(com\.microproject\.[\w.$]+)"', body))
        self.assertGreater(len(types), 3)
        root = "modules/*/src/main/java/"
        self.assertEqual([], sorted(name for name in types
                                    if not any(ROOT.glob(root + name.split("$")[0].replace(".", "/") + ".java"))))

    def test_restart_uses_the_first_process_receipt_before_open_and_after_reopen(self):
        journey = (ROOT / ".github/scripts/invoke-installed-journey.ps1").read_text(encoding="utf-8")
        self.assertIn("$journeyArguments.FirstSavedSha256 = $record.details.savedSha256", self.smoke)
        phases = self.smoke.index("@('first','second')")
        init = self.smoke.index("$previous = $null", phases)
        prior = self.smoke.index('journey-$case-$previous.json', init)
        guard = self.smoke.index("$record.processId -ne $proofs[$previous].windowPid", prior)
        digest = self.smoke.index("$journeyArguments.FirstSavedSha256 = $record.details.savedSha256", guard)
        launch = self.smoke.index("$proofs[$phase] = @(Invoke-PackagedLaunch", digest)
        advance = self.smoke.index("$previous = $phase", launch)
        self.assertLess(init, prior)
        self.assertLess(prior, guard)
        self.assertLess(guard, digest)
        self.assertLess(digest, launch)
        self.assertLess(launch, advance)
        self.assertIn("-not $proofs[$previous].windowExitedBeforeCleanup", self.smoke[prior:guard])
        self.assertIn("$receipt.processId -ne $proofs[$p].windowPid", self.smoke[advance:])
        before = journey.index("Add-Check 'saved MPO SHA-256 before reopen' $FirstSavedSha256 $observed")
        self.assertLess(before, journey.index("Invoke-NativeFilePicker -Path $SavedPath"))
        self.assertLess(before, journey.index('Invoke-NativeFilePicker -Path $openPath -Purpose "Open backward plan ($Phase)"'))
        self.assertCountEqual(re.findall(
            r"Add-Check '([^']+ SHA-256 after reopen)' \$FirstSavedSha256", journey), [
            "saved copy SHA-256 after reopen",
            "saved new project SHA-256 after reopen",
            "backward copy SHA-256 after reopen",
        ])
        self.assertNotIn("$savedBefore", journey)

    def test_picker_reacquires_only_its_verified_owner_before_input(self):
        journey = (ROOT / ".github/scripts/invoke-installed-journey.ps1").read_text(encoding="utf-8")
        loop = journey.index("# Windows can return foreground")
        owner = journey.index("$foreground -eq $picker.Owner", loop)
        pid = journey.index("WindowPid($foreground) -eq $ProcessId", owner)
        picker = journey.index("WindowPid($picker.Handle) -eq $ProcessId", pid)
        activate = journey.index("ActivateOwnedPicker($picker.Handle, $picker.Owner, $ProcessId)", picker)
        ready = journey.index("::ReadyForInput($picker.Handle, $edit.Handle, $ProcessId)", activate)
        focus = journey.index("& $requireFilenameFocus", ready)
        paste = journey.index("Set-Clipboard -Value $Path", focus)
        helper = journey[journey.index("public static void ActivateOwnedPicker"):journey.index("public static bool TryClickPickerEdit")]
        for guard in ["foreground!=owner", "WindowPid(owner)!=expectedPid", "WindowPid(picker)!=expectedPid",
                      "WindowFromPoint(p)!=picker", "IsWindowVisible(picker)", "IsWindowEnabled(picker)"]:
            self.assertIn(guard, helper)
        self.assertLess(loop, owner)
        self.assertLess(activate, ready)
        self.assertLess(focus, paste)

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
