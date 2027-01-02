import re
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]


class ReleaseWorkflowPolicyTest(unittest.TestCase):
	@classmethod
	def setUpClass(cls):
		cls.gui = (REPO_ROOT / ".github" / "workflows" / "gui-acceptance.yml").read_text(encoding="utf-8")
		cls.build = (REPO_ROOT / ".github" / "workflows" / "build.yml").read_text(encoding="utf-8")
		cls.release = (REPO_ROOT / ".github" / "workflows" / "release-and-pages.yml").read_text(encoding="utf-8")
		cls.gui_build = (REPO_ROOT / "modules" / "microproject_ui" / "build.gradle.kts").read_text(encoding="utf-8")
		cls.gui_gate = (REPO_ROOT / ".github" / "workflows" / "windows-gui-gate.yml").read_text(encoding="utf-8")

	def test_stable_german_lane_runs_once_with_exact_evidence(self):
		runner = (REPO_ROOT / ".github/scripts/run-gui-acceptance.ps1").read_text(encoding="utf-8")
		self.assertIn("          - ja\n          - en\n          - de", self.gui)
		self.assertIn("[ValidateSet('ja', 'en', 'de')]", runner)
		self.assertIn('"de" -> "DE"', self.gui_build)
		self.assertIn("$StableReleaseGate -and $Suite -eq 'full' -and $Part -ne 'functional'", runner)
		block = runner.split("$germanTests = @(", 1)[1].split("  }", 1)[0]
		self.assertIn("-PguiTestLocale=de", block)
		self.assertIn("-requiredTests $germanTests -FileSelectors", block)
		self.assertIn("Assert-GermanGuiLocale $guiArtifacts $requiredTests", runner)
		self.assertIn("german-gate.json", runner)
		for name in ("GermanCoreLocalization", "GermanInvalidInput", "UsabilityLocaleRebuild"):
			self.assertEqual(1, block.count(name + "GuiAcceptanceTest."))

	def test_translation_check_runs_between_java_setup_and_gradle(self):
		verify = self.build.split("  verify:\n", 1)[1].split("\n  build:", 1)[0]
		check = verify.index("run: java -cp modules/microproject_core/src/main/resources "
			"modules/microproject_core/src/test/java/com/microproject/i18n/ClientTranslationCheck.java")
		self.assertLess(verify.index("actions/setup-java@"), check)
		self.assertLess(check, verify.index("gradle/actions/setup-gradle@"))
		self.assertNotIn("if:", verify[verify.rindex("      - name:", 0, check):check])

	def test_build_tests_every_release_os_after_merge_and_keeps_test_reports(self):
		self.assertRegex(self.build, r"(?ms)^  workflow_dispatch:\n    inputs:\n      runner_os:.*?default: ubuntu-latest\n        type: choice\n        options:\n          - ubuntu-latest\n          - windows-latest\n          - macos-latest")
		self.assertIn(
			"""github.event_name == 'pull_request' && fromJSON('["ubuntu-latest","windows-latest"]') """
			"""|| fromJSON('["ubuntu-latest","windows-latest","macos-latest"]')""", self.build)
		self.assertIn("fail-fast: false", self.build)
		self.assertIn("needs: verify", self.build)
		self.assertIn('test "${{ needs.verify.result }}" = success', self.build)
		self.assertRegex(self.build, r"(?ms)- name: Install fonts used by report rendering tests\n        if: runner.os == 'Linux'\n")
		self.assertIn("if: always()", self.build)
		self.assertIn("modules/**/build/reports/tests/test", self.build)
		self.assertIn("modules/**/build/test-results/test", self.build)
		self.assertIn("if: failure()", self.release)
		self.assertIn("failed-gradle-test-reports-${{ matrix.platform }}-${{ github.run_id }}", self.release)
		self.assertIn("modules/**/build/test-results/test/*.xml", self.release)
		self.assertIn("modules/**/build/reports/tests/test/**", self.release)

	def test_pull_request_gui_gate_is_named_and_defaults_to_smoke(self):
		self.assertRegex(self.gui, r"(?m)^name: GUI acceptance$")
		self.assertRegex(self.gui, r"(?ms)^  gui-acceptance:\n    name: GUI acceptance\b")
		self.assertRegex(self.gui, r"(?ms)gui_suite:\n.*?default: smoke\n.*?options:\n          - smoke\n          - journeys\n          - visual\n          - full")
		self.assertIn("$requestedSuite = 'smoke'", self.gui)
		self.assertNotIn("codex/stable-", self.gui)

	def test_gui_monkey_is_limited_to_unfiltered_manual_runs_and_schedules(self):
		monkey_job = re.search(r"(?ms)^  gui-monkey:\r?\n(.*)\Z", self.gui).group(1)
		self.assertIn("github.event_name == 'schedule'", monkey_job)
		self.assertIn("github.event_name == 'workflow_dispatch'", monkey_job)
		self.assertIn("!inputs.issue_967_fresh_process", monkey_job)
		self.assertIn("!inputs.gui_test_filter", monkey_job)

	def test_scheduled_and_manual_full_runs_use_the_parallel_gate_with_every_test(self):
		full_job = re.search(r"(?ms)^  full-gui:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.gui).group(1)
		self.assertIn("uses: ./.github/workflows/windows-gui-gate.yml", full_job)
		self.assertIn("suite: full", full_job)
		self.assertIn("stable_release_gate: false", full_job)
		self.assertIn("github.event_name == 'schedule'", full_job)
		self.assertIn("inputs.gui_suite == 'full'", full_job)
		single_job = re.search(r"(?ms)^  gui-acceptance:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.gui).group(1)
		self.assertIn("if: ${{ github.event_name != 'schedule' && (github.event_name != 'workflow_dispatch' || inputs.gui_suite != 'full'", single_job)

	def test_stable_release_has_one_full_gate_and_no_stable_tag_trigger(self):
		self.assertRegex(self.release, r"(?ms)^  push:\n.*?^    tags: \['v\*-beta\.\*'\]")
		self.assertNotRegex(self.release, r"(?m)^    tags: \['v\*'\]")
		self.assertIn("if ($env:GITHUB_EVENT_NAME -eq 'workflow_dispatch' -and '${{ inputs.release_channel }}' -eq 'stable') { $isStableCandidate = $true }", self.release)
		self.assertIn("if ($env:GITHUB_REF_TYPE -eq 'branch' -and $env:GITHUB_REF_NAME -like 'release/stable-*') { $isStableCandidate = $true }", self.release)
		self.assertRegex(self.release, re.escape("if ($isStableCandidate -and $requestedSuite -ne 'full') { throw 'Stable releases require gui_suite=full.' }"))

	def test_release_gui_gate_runs_every_full_suite_class_once_across_parallel_legs(self):
		gate_job = re.search(r"(?ms)^  windows-gui-gate:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release).group(1)
		self.assertIn("needs: gui-gate-plan", gate_job)
		self.assertIn("uses: ./.github/workflows/windows-gui-gate.yml", gate_job)
		self.assertIn("suite: ${{ needs.gui-gate-plan.outputs.suite }}", gate_job)
		self.assertRegex(self.gui_gate, r"(?ms)^on:\n  workflow_call:\n.*?^  workflow_dispatch:")
		self.assertIn("fail-fast: false", self.gui_gate)
		self.assertIn("include: ${{ fromJSON(needs.plan.outputs.legs) }}", self.gui_gate)
		self.assertIn("$shardCount = 4", self.gui_gate)
		self.assertIn("part = 'functional'; shard = $_; shard_count = $shardCount", self.gui_gate)
		self.assertIn("leg = 'visual'; part = 'visual'", self.gui_gate)
		self.assertIn("ref: ${{ github.sha }}", self.gui_gate)
		self.assertIn("gradlew.bat installDist", self.gui_gate)
		self.assertIn("gui-acceptance-evidence-${{ github.run_id }}-${{ matrix.leg }}", self.gui_gate)
		self.assertIn("modules/microproject_ui/build/test-results/guiTest", self.gui_gate)
		runner = (REPO_ROOT / ".github" / "scripts" / "run-gui-acceptance.ps1").read_text(encoding="utf-8")
		self.assertIn("[ValidateSet('all', 'functional', 'visual')]", runner)
		self.assertIn("if ($Part -ne 'visual') {", runner)
		self.assertIn("-and $Part -ne 'functional'", runner)
		self.assertIn('$functionalArgs += "-PguiTestShard=$Shard/$ShardCount"', runner)
		self.assertIn("Write-GuiClassDurations $label", runner)
		self.assertIn('providers.gradleProperty("guiTestShard")', self.gui_build)
		self.assertIn('tasks.register("guiTestShardPlan")', self.gui_build)
		self.assertIn("must cover every full-suite class exactly once", self.gui_build)

	def test_unix_packages_run_on_manual_flag_or_stable_branch_push(self):
		condition = re.search(r"(?m)^  unix-packages:\r?\n    if: \$\{\{(.*)\}\}\s*$", self.release).group(1).strip()
		self.assertEqual(
			"(github.event_name == 'workflow_dispatch' && inputs.build_unix_packages) || "
			"(github.event_name == 'push' && github.ref_type == 'branch' && startsWith(github.ref_name, 'release/stable-'))",
			condition,
		)
		self.assertIn("github.event_name == 'workflow_dispatch' && inputs.build_unix_packages", condition)
		self.assertIn("github.ref_type == 'branch' && startsWith(github.ref_name, 'release/stable-')", condition)
		self.assertNotIn("release/beta-", condition)
		self.assertNotIn("github.ref_type == 'tag'", condition)

	def test_windows_build_runs_in_parallel_and_publish_waits_for_required_jobs(self):
		windows_job = re.search(r"(?ms)^  windows-release:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release).group(1)
		publish_job = re.search(r"(?ms)^  release:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release).group(1)
		self.assertNotRegex(windows_job, r"(?m)^    needs:")
		self.assertIn("needs: [windows-release, windows-gui-gate, windows-responsiveness-soak, windows-japanese-ime, unix-packages]", publish_job)
		self.assertIn("needs.windows-release.result == 'success'", publish_job)
		self.assertIn("needs.windows-gui-gate.result == 'success'", publish_job)
		self.assertNotIn("run-gui-acceptance.ps1", windows_job)
		self.assertIn("needs.unix-packages.result == 'success' || needs.unix-packages.result == 'skipped'", publish_job)
		self.assertIn("windows-release-assets-${{ github.run_id }}", windows_job)
		self.assertIn("windows-release-assets-${{ github.run_id }}", publish_job)
		self.assertIn("ref: ${{ github.sha }}", publish_job)
		self.assertIn("target_commitish: ${{ github.sha }}", publish_job)
		self.assertIn("needs.windows-release.outputs.release_tag", publish_job)
		self.assertIn("needs.windows-release.outputs.notes_path", publish_job)

	def test_stable_responsiveness_soak_runs_on_its_own_exact_sha_runner_and_gates_publish(self):
		soak_job = re.search(r"(?ms)^  windows-responsiveness-soak:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release).group(1)
		publish_job = re.search(r"(?ms)^  release:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release).group(1)
		self.assertIn("release_channel == 'stable'", soak_job)
		self.assertIn("startsWith(github.ref_name, 'release/stable-')", soak_job)
		self.assertIn("runs-on: windows-latest", soak_job)
		self.assertIn("ref: ${{ github.sha }}", soak_job)
		self.assertIn("run-gui-acceptance.ps1", soak_job)
		self.assertIn("-TestFilter com.microproject.ui.frame.ViewResponsivenessSoakGuiAcceptanceTest", soak_job)
		self.assertNotIn("ViewResponsivenessSoakGuiAcceptanceTest.", soak_job)
		self.assertIn("gui-responsiveness-soak-${{ github.run_id }}", soak_job)
		self.assertIn("if-no-files-found: error", soak_job)
		self.assertIn("modules/microproject_ui/build/test-results/guiTest", soak_job)
		self.assertIn("modules/microproject_ui/build/reports/guiTest-artifacts", soak_job)
		self.assertIn("windows-responsiveness-soak", publish_job)
		self.assertIn("needs.windows-responsiveness-soak.result == 'success'", publish_job)
		self.assertIn("needs.windows-release.outputs.prerelease == 'true'", publish_job)
		self.assertIn("needs.windows-responsiveness-soak.result == 'skipped'", publish_job)

	def test_only_stable_release_full_suite_excludes_the_separately_required_soak_class(self):
		runner = (REPO_ROOT / ".github" / "scripts" / "run-gui-acceptance.ps1").read_text(encoding="utf-8")
		self.assertIn("if ($StableReleaseGate) {\n        $functionalArgs += @('-PguiTestExcludeResponsivenessSoak=true', '-PguiTestExcludeJapaneseIme=true')", runner)
		self.assertIn('& python $receiptChecker --gui-reports $testResults', runner)
		self.assertIn('throw "GUI gate did not produce passing Gradle test evidence:', runner)
		self.assertIn("-StableReleaseGate", self.gui_gate)
		self.assertIn("stable_release_gate: ${{ needs.gui-gate-plan.outputs.stable == 'true' }}", self.release)
		self.assertIn('providers.gradleProperty("guiTestExcludeResponsivenessSoak").orElse("false")', self.gui_build)
		self.assertIn('excludeTestsMatching("com.microproject.ui.frame.ViewResponsivenessSoakGuiAcceptanceTest")', self.gui_build)
		self.assertIn("if (onlyClass == null && excludeResponsivenessSoak)", self.gui_build)
		self.assertNotIn("guiTestExcludeResponsivenessSoak", self.gui)
		self.assertNotIn("-PguiTestExcludeResponsivenessSoak=true", self.release.split("  windows-responsiveness-soak:", 1)[1].split("\n  release:", 1)[0])
		soak_source = (REPO_ROOT / "modules" / "microproject_ui" / "src" / "guiTest" / "java" /
			"com" / "microproject" / "ui" / "frame" / "ViewResponsivenessSoakGuiAcceptanceTest.java").read_text(encoding="utf-8")
		self.assertIn("@Test", soak_source)
		self.assertIn("void mpoViewsStayResponsiveDuringLongSession(", soak_source)


	def test_stable_japanese_ime_jobs_do_not_drop_or_duplicate_journeys(self):
		ime_job = self.release.split("  windows-japanese-ime:", 1)[1].split("\n  release:", 1)[0]
		soak_job = self.release.split("  windows-responsiveness-soak:", 1)[1].split("\n  windows-japanese-ime:", 1)[0]
		self.assertEqual(ime_job.splitlines()[1], soak_job.splitlines()[1])
		for required in ("runs-on: windows-latest", "ref: ${{ github.sha }}", "installDist",
				"-JapaneseImeOnly", "gui-japanese-ime-${{ github.run_id }}", "build/test-results/guiTest",
				"build/reports/guiTest-artifacts"):
			self.assertIn(required, ime_job)
		self.assertNotIn("needs:", ime_job)
		publish = self.release.split("\n  release:", 1)[1].split("\n  pages:", 1)[0]
		self.assertIn("needs.windows-japanese-ime.result == 'success' || (needs.windows-release.outputs.prerelease == 'true' && needs.windows-japanese-ime.result == 'skipped')", publish)
		script = (REPO_ROOT / ".github/scripts/run-gui-acceptance.ps1").read_text(encoding="utf-8-sig")
		selectors = ["com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest.robotTypesANewJapaneseTaskNameAndSurvivesMpoReload",
			"com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest.robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes",
			"com.microproject.ui.frame.CellInputGuiAcceptanceTest.nativeJapaneseImeTaskInformationCommitsOnlyConfirmedInput"]
		selected = script.split("$japaneseImeTests = @(", 1)[1].split(")", 1)[0]
		self.assertEqual(selectors, re.findall(r"'([^']+)'", selected))
		excluded = self.gui_build.split("if (onlyClass == null && excludeJapaneseIme) {", 1)[1].split("val guiTestShard", 1)[0]
		self.assertEqual(selectors, re.findall(r'excludeTestsMatching\("([^"]+)"\)', excluded))
		self.assertIn("Invoke-GuiGate 'japanese-ime-ja-100' $imeArgs 1200 -requiredTests $japaneseImeTests", script)
		self.assertIn("'-PguiTestExcludeJapaneseIme=true'", script.split("if ($StableReleaseGate) {", 1)[1].split("}", 1)[0])
		self.assertIn("-not $StableReleaseGate -and [string]::IsNullOrWhiteSpace($TestFilter)", script)
		self.assertNotIn("JapaneseImeOnly", self.gui)
		self.assertIn("'ime-new-input.txt'", script)
		self.assertIn("'ime-reconversion.txt'", script)
		self.assertIn("reconverted:", script)
		self.assertIn("'ime-task-information.txt'", script)
		self.assertIn("@('tab', 'mouse', 'ok', 'cancel', 'escape', 'commit')", script)
		self.assertIn("$dialogLines.Count -ne 6", script)
		self.assertIn("$routeLines.Count -ne 1", script)
		self.assertIn(" traversed=1 ", script)
		self.assertIn(" ok-actions=[1-9][0-9]* ", script)
		self.assertIn(" cancel-actions=[1-9][0-9]* ", script)
		self.assertIn(" native-committed=0 ", script)
		self.assertIn("'ime-task-information-observations.txt'", script)
		self.assertIn("first=settled:0,tab:0,", script)
		self.assertIn(" native-tab-held=1 native-tab-owned-pending=1 ", script)
		self.assertIn("PASS commit native-preedit=[1-9][0-9]* native-committed=[1-9][0-9]*", script)

	def test_rehearsal_runs_the_stable_jobs_but_can_never_publish(self):
		dispatch_inputs = re.search(r"(?ms)^  workflow_dispatch:\r?\n    inputs:\r?\n(.*?)(?=^\S)", self.release).group(1)
		self.assertRegex(dispatch_inputs, r"(?m)^      rehearsal:\r?\n(?:        .*\r?\n)*?        default: false\r?\n        type: boolean\r?$")
		header, jobs = self.release.split("\njobs:\n", 1)
		parts = re.split(r"(?m)^  ([A-Za-z_][\w-]*):[ \t]*(?:#.*)?$", jobs)
		bodies = dict(zip(parts[1::2], parts[2::2]))
		# A new job must be reviewed here: does a rehearsal run it, and can it write?
		self.assertEqual({"unix-packages", "windows-release", "gui-gate-plan", "windows-gui-gate",
			"windows-responsiveness-soak", "windows-japanese-ime", "release", "pages"}, set(bodies))
		# The guard must be a plain leading conjunct: nothing after it may turn publishing back on.
		condition = re.search(r"(?m)^    if: \$\{\{ (.*) \}\}$", bodies["release"]).group(1)
		self.assertTrue(condition.startswith("!inputs.rehearsal && always() && !cancelled() && "), condition)
		depth = 0
		for index, character in enumerate(condition):
			depth += {"(": 1, ")": -1}.get(character, 0)
			self.assertFalse(depth == 0 and condition.startswith("||", index), "top-level || bypasses the rehearsal guard")
		# Pages follows the release job: a skipped release leaves it skipped too.
		self.assertRegex(bodies["pages"], r"(?m)^    needs: release$")
		self.assertNotRegex(re.search(r"(?m)^    if: (.*)$", bodies["pages"]).group(1), r"always\(\)|failure\(\)|cancelled\(\)")
		# No other job holds a token that could publish, whatever its steps do.
		self.assertRegex(header, r"(?m)^permissions:\n  contents: read\n\n")
		for job_id, body in bodies.items():
			if job_id not in ("release", "pages"):
				self.assertNotRegex(body, r"(?m)^    permissions:|\bwrite\b|\bsecrets\b", job_id)
				self.assertNotRegex(body, r"(?m)^    if: .*rehearsal", job_id)
		self.assertIn("group: release-and-pages-${{ github.ref }}${{ inputs.rehearsal && '-rehearsal' || '' }}", header)
		# Only a rehearsal may leave the release branch or go on with a stale file ledger.
		windows, unix = bodies["windows-release"], bodies["unix-packages"]
		self.assertRegex(windows, r"if \('\$\{\{ inputs\.rehearsal \}\}' -ne 'true'\) \{\n"
			r" +if \(.*\n +throw 'Stable releases must run from a release/stable-MAJOR\.MINOR\.PATCH branch\.'")
		self.assertRegex(unix, r"if \[\[ '\$\{\{ inputs\.release_channel \}\}' == stable && '\$\{\{ inputs\.rehearsal \}\}' == true \]\]; then\n"
			r" +channel=stable\n +elif \[\[ '\$\{\{ inputs\.release_channel \}\}' == stable \]\]; then\n +\[\[ \"\$GITHUB_REF_NAME\"")
		self.assertEqual(1, self.release.count("continue-on-error:"))
		self.assertIn("continue-on-error: ${{ inputs.rehearsal == true }}\n        run: python scripts/license_audit.py --check", windows)

	def test_stable_publication_rechecks_latest_master_and_open_work(self):
		publisher = self.release.split("\n  release:\n", 1)[1]
		guard = publisher.index("- name: Recheck the stable candidate and open work")
		publication = publisher.index("- name: Create GitHub release")
		self.assertLess(guard, publication)
		preflight = publisher[guard:publication]
		self.assertIn("needs.windows-release.outputs.prerelease != 'true'", preflight)
		self.assertIn("issues?state=open&labels=bug&per_page=1", preflight)
		self.assertIn("pulls?state=open&per_page=1", preflight)
		self.assertIn("git/ref/heads/master", preflight)
		self.assertIn("$master -ne $env:CANDIDATE_SHA", preflight)
		dispatch_inputs = re.search(r"(?ms)^  workflow_dispatch:\r?\n    inputs:\r?\n(.*?)(?=^\S)", self.release).group(1)
		self.assertRegex(dispatch_inputs, r"(?m)^      waive_open_work_reason:\r?\n(?:        .*\r?\n)*?        type: string\r?$")
		self.assertRegex(dispatch_inputs, r"(?ms)^      waive_open_work_reason:\r?\n.*?default: ''")
		self.assertIn("WAIVE_OPEN_WORK_REASON: ${{ inputs.waive_open_work_reason }}", preflight)
		self.assertIn(
			"$waiveOpenWork = $env:RELEASE_EVENT -eq 'workflow_dispatch' -and $env:RELEASE_CHANNEL_INPUT -eq 'stable' -and $waiveReason -ne ''",
			preflight,
		)
		waived, enforced = preflight.split("if ($waiveOpenWork) {", 1)[1].split("} else {", 1)
		self.assertIn("::warning::", waived)
		self.assertIn("$waiveReason", waived)
		self.assertNotIn("throw 'Stable publication requires zero", waived)
		enforced, after = enforced.split("\n          }", 1)
		self.assertIn("throw 'Stable publication requires zero open bugs.'", enforced)
		self.assertIn("throw 'Stable publication requires zero open pull requests.'", enforced)
		self.assertIn("git/ref/heads/master", after)
		self.assertIn("throw 'Stable publication requires the current master commit.'", after)
		self.assertNotIn("git/ref/heads/master", waived + enforced)

	def test_release_assets_follow_unix_job_result_not_dispatch_event(self):
		download = re.search(
			r"(?ms)^      - name: Download Linux and macOS packages\r?\n(.*?)(?=^      - name: )",
			self.release,
		).group(1)
		stage = re.search(
			r"(?ms)^  release:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release
		).group(1)
		self.assertIn("if: ${{ needs.unix-packages.result == 'success' }}", download)
		self.assertIn("UNIX_RESULT: ${{ needs.unix-packages.result }}", stage)
		self.assertIn("if ($env:UNIX_RESULT -eq 'success')", stage)
		self.assertNotIn("inputs.build_unix_packages", download + stage)

	def test_release_publishes_only_distribution_packages(self):
		stage = re.search(
			r"(?ms)^      - name: Stage release assets\r?\n(.*?)(?=^      - name: )",
			re.search(r"(?ms)^  release:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release).group(1),
		).group(1)
		windows_stage = re.search(
			r"(?ms)^      - name: Stage release assets\r?\n(.*?)(?=^      - name: )",
			re.search(r"(?ms)^  windows-release:\r?\n(.*?)(?=^  [a-z][a-z-]*:\r?$)", self.release).group(1),
		).group(1)
		self.assertEqual(
			{
				"$($package[0].Name)",
			},
			set(re.findall(r'"release-assets/([^"]+)"', stage)),
		)
		self.assertEqual(
			{"microProject-latest.msi", "microProject-latest-app-image.zip", "microProject-$version.msi", "microProject-$version-app-image.zip"},
			set(re.findall(r'"windows-assets/([^"]+)"', windows_stage)),
		)
		self.assertIn("Get-ChildItem -LiteralPath windows-assets -File | Copy-Item -Destination release-assets", stage)
		self.assertIn("$env:PRERELEASE -eq 'true'", stage)
		self.assertIn("$actualWindowsAssets -join", stage)
		self.assertIn("-cne ($expectedWindowsAssets -join", stage)
		self.assertIn("Expected exactly two Windows release assets", stage)
		self.assertIn("files: release-assets/*", self.release)
		for retired in ("SHA256SUMS", "configuration.xml", "generateUpdateConfiguration", "*.jar"):
			self.assertNotIn(retired, self.release)
		wrapper = "scripts/package_unix_app_image.sh"
		self.assertEqual(2, self.release.count(wrapper))
		self.assertEqual(1, self.build.count(wrapper))
		packaging = (REPO_ROOT / wrapper).read_text(encoding="utf-8")
		self.assertIn("--main-class com.microproject.ui.app.Main", packaging)
		self.assertIn("--main-jar microproject_ui.jar", packaging)
		self.assertRegex(packaging, r"(?m)^modules=.*\bjdk\.charsets\b")
		self.assertIn("Packaged runtime is missing jdk.charsets", packaging)
		self.assertNotIn("com.microproject.bootstrap", self.release)
		self.assertNotIn("microproject.updates.enabled", self.release)

	def test_visual_gate_keeps_all_classes_and_only_the_reviewed_task_information_methods(self):
		runner = (REPO_ROOT / ".github" / "scripts" / "run-gui-acceptance.ps1").read_text(encoding="utf-8")
		class_block = re.search(r"\$visualClasses = @\((.*?)\n\)", runner, re.S).group(1)
		classes = re.findall(r"'([^']+GuiAcceptanceTest)'", class_block)
		task_info = "com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest"
		# The full visual matrix keeps its reviewed class coverage. The English 100%
		# font reference is a separate opt-in smoke leg, not another visual class.
		expected_classes = {
			"com.microproject.ui.dialog.ProjectDialogGuiAcceptanceTest",
			"com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogGuiAcceptanceTest",
			"com.microproject.ui.dialog.ProjectInformationDialogGuiAcceptanceTest",
			"com.microproject.ui.dialog.BaselineDialogGuiAcceptanceTest",
			"com.microproject.ui.dialog.ResourceMappingDialogGuiAcceptanceTest",
			"com.microproject.ui.view.spreadsheet.TaskInformationGuiAcceptanceTest",
			"com.microproject.ui.frame.workspace.DefaultFrameManagerGuiAcceptanceTest",
			"com.microproject.ui.shell.WindowShellNativeDecorationGuiAcceptanceTest",
			"com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest",
			"com.microproject.ui.frame.JapaneseSheetFontGuiAcceptanceTest",
			"com.microproject.ui.dialog.FlatLafLegacyDialogRefreshGuiAcceptanceTest",
			"com.microproject.ui.frame.RibbonExternalCommandGuiAcceptanceTest",
			"com.microproject.ui.dialog.PreferencesCustomizeGuiAcceptanceTest",
		}
		self.assertEqual(expected_classes, set(classes))
		self.assertEqual(len(expected_classes), len(classes))
		font_method = "com.microproject.ui.frame.JapaneseSheetFontGuiAcceptanceTest.physicalTaskAndResourceNameFontsAndGeometryMatchUiLocale"
		self.assertNotIn(font_method, class_block)
		self.assertIn("GUI_FONT_REFERENCE_3593: ${{ github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository && contains(github.event.pull_request.body, '<!-- gui-font-reference:3593 -->') }}", self.gui)
		font_block = re.search(r"(?ms)^    if \(\$env:GUI_FONT_REFERENCE_3593 -eq 'true'\) \{\n(.*?)^    \}", runner).group(1)
		self.assertIn(f"$sheetFontReferenceTest = '{font_method}'", font_block)
		self.assertIn("'-PguiTestLocale=en', '-PguiTestUiScale=1.0', '-PguiTestSuite=full'", font_block)
		self.assertIn("Invoke-GuiGate 'supplemental-sheet-font-en-100' $sheetFontReferenceArgs 1200 -requiredTests @($sheetFontReferenceTest)", font_block)
		self.assertEqual(1, runner.count("Invoke-GuiGate 'supplemental-sheet-font-en-100'"))
		self.assertNotIn(task_info, classes)
		self.assertIn("foreach ($testClass in $visualTests)", runner)
		self.assertIn('$visualTests = @($visualClasses + @($taskInformationVisualMethods | ForEach-Object { "$taskInformationTestClass.$_" }))', runner)
		gui_build = (REPO_ROOT / "modules" / "microproject_ui" / "build.gradle.kts").read_text(encoding="utf-8")
		self.assertIn('providers.gradleProperty("guiTestSuite").orElse("full")', gui_build)
		self.assertIn('} else require(guiTestSuite == "full")', gui_build)
		self.assertNotIn("excludeTags", gui_build)
		method_block = re.search(r"\$taskInformationVisualMethods = @\((.*?)\n\)", runner, re.S).group(1)
		methods = re.findall(r"'([^']+)'", method_block)
		self.assertEqual(21, len(methods))
		self.assertEqual(len(methods), len(set(methods)))
		for method in (
			"physicalReportPrintPreviewShowsEveryPageThroughTheSharedGraphPageableRoute",
			"robotOpensIssue590DialogsWithoutClippedText",
			"physicalSelectedTasksZoomFitsBothSeparatedGanttTasksWithoutChangingModelOrUndo",
			"physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors",
			"secondaryDocumentWindowUsesTheSameRibbonShell",
		):
			self.assertIn(method, methods)
		source = (REPO_ROOT / "modules" / "microproject_ui" / "src" / "guiTest" / "java" /
			"com" / "microproject" / "ui" / "frame" / "TaskInformationRibbonGuiAcceptanceTest.java").read_text(encoding="utf-8")
		for method in methods:
			self.assertRegex(source, rf"(?m)^\s*@Test\s*(?:\r?\n\s*@[^\r\n]+\s*)*(?:\r?\n\s*)+void\s+{re.escape(method)}\s*\(")
		self.assertIn("Visual GUI test method must map to exactly one @Test source method", runner)

	def test_hosted_gui_watcher_blocks_win_a_and_is_cleaned_up(self):
		runner = (REPO_ROOT / ".github" / "scripts" / "run-gui-acceptance.ps1").read_text(encoding="utf-8")
		watcher = (REPO_ROOT / ".github" / "scripts" / "dismiss-hosted-windows-performance-dialogs.ps1").read_text(encoding="utf-8")
		self.assertIn("Start-HostedPolicies\n  Test-HostedQuickSettingsDisabled", runner)
		self.assertIn("hosted Win\\+A keyboard guard installed", runner)
		self.assertIn("blocked Win\\+A", runner)
		self.assertIn("function Complete-GuiAcceptanceCleanup {\n  Stop-HostedWarningWatcher\n}", runner)
		self.assertIn("SetWindowsHookEx(WhKeyboardLl", watcher)
		self.assertIn("UnhookWindowsHookEx(hook)", watcher)
		self.assertIn("if ((key == VkLWin || key == VkRWin) && (down || up))", watcher)
		self.assertIn("key == VkA && windowsKeyDown", watcher)
		self.assertIn("while (GetMessage(out message, IntPtr.Zero, 0, 0) > 0)", watcher)
		self.assertNotIn("DoEvents", watcher)
		self.assertIn("IsStartSearchVisible", runner)
		self.assertNotIn("DisableControlCenter", runner + watcher)
		self.assertNotIn("NoWinKeys", runner + watcher)

	def test_hosted_warning_watcher_starts_before_preflight_and_stops_in_finally(self):
		runner = (REPO_ROOT / ".github" / "scripts" / "run-gui-acceptance.ps1").read_text(encoding="utf-8")
		self.assertIn("function Start-HostedPolicies {\n  if ($script:isGitHubActions) { Start-HostedWarningWatcher }\n}", runner)
		self.assertIn("finally {\n  Complete-GuiAcceptanceCleanup", runner)
		self.assertIn("function Complete-GuiAcceptanceCleanup {\n  Stop-HostedWarningWatcher\n}", runner)

	def test_gui_runner_diagnostics_are_isolated_and_restore_registry_values(self):
		diagnostics = (REPO_ROOT / ".github" / "workflows" / "gui-runner-desktop-diagnostics.yml").read_text(encoding="utf-8")
		self.assertIn("workflow_dispatch:", diagnostics)
		self.assertIn("pull_request:", diagnostics)
		self.assertIn("runs-on: windows-latest", diagnostics)
		self.assertIn("Test-RegistryDwordWriteAndRestore", diagnostics)
		self.assertIn("finally {", diagnostics)
		self.assertIn("Registry probe restoration failed", diagnostics)
		self.assertIn("Press-WinN", diagnostics)
		self.assertIn("IsNotificationCenterWindow(GetForegroundWindow())", diagnostics)
		self.assertIn("Save-DesktopEvidence 'win-n-with-policy-before-reboot'", diagnostics)
		self.assertIn("Save-DesktopEvidence 'win-n-after-policy-restore'", diagnostics)
		self.assertIn("Ensure-PanelClosed 'baseline'", diagnostics)
		self.assertIn("Ensure-PanelClosed 'policy-active'", diagnostics)
		self.assertIn("Ensure-PanelClosed 'policy-restored'", diagnostics)
		self.assertIn("Policy cleanup: $policyRestoreState", diagnostics)
		self.assertNotIn("run-gui-acceptance.ps1", diagnostics)
		self.assertNotIn("gradlew", diagnostics)

	def test_supplemental_gui_methods_use_exact_file_selectors_not_long_command_line(self):
		runner = (REPO_ROOT / ".github" / "scripts" / "run-gui-acceptance.ps1").read_text(encoding="utf-8-sig")
		block = re.search(r"\$supplementalTests = @\((.*?)\n    \)", runner, re.S).group(1)
		names = re.findall(r"^\s*'([\w.]+)'", block, re.M)
		self.assertGreater(len(names), 50)
		self.assertEqual(len(names), len(set(names)))
		self.assertGreater(sum(len(" --tests ") + len(name) for name in names), 8191,
			"real fully qualified selectors must exceed the Windows cmd.exe limit to exercise file transport")
		self.assertIn("-requiredTests $supplementalTests -FileSelectors", runner)
		self.assertNotIn("foreach ($required in $supplementalTests)", runner)
		self.assertIn("WriteAllLines($selectorFile, $requiredTests", runner)
		self.assertIn("-PguiTestSelectorsFile=$selectorFile", runner)
		self.assertIn("Assert-ExactGuiTestEvidence $label $resultFiles $requiredTests $invocationStartedUtc", runner)
		build = (REPO_ROOT / "modules/microproject_ui/build.gradle.kts").read_text(encoding="utf-8")
		self.assertIn('gradleProperty("guiTestSelectorsFile")', build)
		self.assertIn("selectors.forEach { includeTestsMatching(it) }", build)
		self.assertIn("inputs.file(selectorFile)", build)
		self.assertIn("exactMethod.matches(it)", build)
		self.assertIn('guiTestSelectorsFile cannot be combined with --tests', build)
		self.assertIn('gradle.startParameter.taskNames.none', build)
		selector_pattern = re.search(r'val exactMethod = Regex\("""(.*?)"""\)', build).group(1)
		self.assertTrue(all(re.fullmatch(selector_pattern, name) for name in names))
		for invalid in ("*", "OtherClass.*", "com.microproject.ui.frame.CellInputGuiAcceptanceTest", "com.microproject.ui.Frame.Inner", names[0] + " "):
			self.assertIsNone(re.fullmatch(selector_pattern, invalid))


if __name__ == "__main__":
	unittest.main()
