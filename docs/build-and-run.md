# Build And Run Runbook

This project has two different build outputs that matter during verification:

- `build` compiles and tests the code.
- `installDist` refreshes the runnable desktop app layout under `modules/microproject_ui/build/install/microproject_ui`.

When you need to execute the app for manual verification, always run the installed layout produced by `installDist`, not an older copy of the generated files.

## Windows Verification Flow

Use this sequence when you want to build and immediately test the desktop app:

```powershell
.\gradlew.bat clean build installDist --console=plain
```

If you also want to remove generated legacy packaging scratch output before rebuilding, use:

```powershell
.\gradlew.bat clean cleanLegacyPackagingArtifacts installDist --console=plain
```

On Linux or macOS, use the checked-in Unix wrapper for the equivalent build:

```sh
bash ./gradlew clean build installDist --console=plain
```

This builds the same source but does not execute a desktop GUI test. Start the
app with the platform launcher from its generated install layout when a desktop
session is available.

On Windows, launch the installed app from:

```powershell
modules\microproject_ui\build\install\microproject_ui\bin\microproject_ui.bat
```

For the quickest repeatable Windows workflow, use the repository launcher instead:

```powershell
.\scripts\run_microproject_clean.bat
```

Or double-click:

```text
scripts\run_microproject.bat
```

That launcher:

1. Stops only existing ProjectLibre Java processes instead of killing every Java process on the machine.
2. Runs `clean build installDist --console=plain`.
3. Starts the installed app layout with a fixed classpath order so `DefaultFormBuilder` resolves to the bundled compatibility shim.

## Why This Matters

`build` alone can leave an already-generated `build/install/...` layout behind from an earlier run. If you execute that stale layout, you may be testing an old `microproject_ui.jar` even though the source tree has already been rebuilt.

To avoid that trap:

1. Run `clean build installDist` before manual UI verification.
2. If you only changed code and want a quicker refresh, at minimum run `installDist` again before launching the app.
3. Treat `modules/microproject_ui/build/install/microproject_ui` as disposable generated output, not a source-controlled artifact.

## Incremental Launcher

Use `scripts\run_microproject.ps1` when you want a logged incremental run instead of a clean rebuild:

```powershell
.\scripts\run_microproject.ps1
.\scripts\run_microproject.ps1 -SkipBuild
.\scripts\run_microproject.ps1 -Clean
.\scripts\run_microproject.ps1 -UiDebug
```

It writes per-run logs under:

- `build\logs\microproject\yyyyMMdd-HHmmss\`
- `build\logs\microproject\latest\`
- `launcher.log`
- `app.stdout.log`
- `app.stderr.log`

`-UiDebug` also enables a focused UI interaction trace at `ui-debug.log`. It records
selection changes, the Information ribbon command, action enablement, and task-dialog
creation/visibility. Use it to determine whether a reported click failed to dispatch,
lost its selection, was rejected by routing, or reached the dialog.

Linux の Robot 検証にも実際のウィンドウ管理機能が必要です。Xvfb だけでは、子 modal を閉じた後の親 window へのフォーカス復帰を検証できません。1920×1080 の Xvfb と Openbox 等の window manager を同じ DISPLAY で起動し、manager の生存を確認してから実行します。Windows の出荷ゲートは通常の Windows desktop 上で実施します。

ローカルに X server と window manager がない場合も、GUI実装や headless 検証を停止する必要はありません。物理Robotの合否は未確認として記録し、Windows 上の [GUI acceptance workflow](../.github/workflows/gui-acceptance.yml) を実行して証跡を得ます。PR/push の既定suiteは `smoke`、scheduled workflow は `full`、stable release は `full` を必須とします。headless build/test は物理GUIの合格証拠として扱いません。

GUI受入は同じRobotケースをlocale／DPI軸でも実行できる。標準は日本語・100%で、
U-21の視覚検査では次のように別プロセスで実行する。

```powershell
.\gradlew.bat :microproject_ui:guiTest '-PguiTestLocale=ja' '-PguiTestUiScale=1' --max-workers=1 --no-daemon --console=plain
.\gradlew.bat :microproject_ui:guiTest '-PguiTestLocale=ja' '-PguiTestUiScale=1.25' --max-workers=1 --no-daemon --console=plain
.\gradlew.bat :microproject_ui:guiTest '-PguiTestLocale=ja' '-PguiTestUiScale=1.5' --max-workers=1 --no-daemon --console=plain
.\gradlew.bat :microproject_ui:guiTest '-PguiTestLocale=en' '-PguiTestUiScale=1' --max-workers=1 --no-daemon --console=plain
.\gradlew.bat :microproject_ui:guiTest '-PguiTestLocale=en' '-PguiTestUiScale=1.25' --max-workers=1 --no-daemon --console=plain
.\gradlew.bat :microproject_ui:guiTest '-PguiTestLocale=en' '-PguiTestUiScale=1.5' --max-workers=1 --no-daemon --console=plain
```

Task command semantics and the per-surface evidence mapping are maintained in
[`docs/msp-task-command-contract.md`](msp-task-command-contract.md).

各実行で画面キャプチャとコンポーネント境界を確認し、倍率指定だけで成功扱いにしない。
標準リボンの全コマンド実クリック掃引は、全ボタンを同時に画面内へ置ける日本語100%で実施する。高DPI実行では画面端を越える試験ウィンドウを無理にクリックせず、同掃引はスキップされ、ダイアログ／タブの視覚レイアウト検査を行う。
この2つの画面幅依存 skip は、`docs/gui-quality-gate.md` の期限付き
`W-464-DPI-FULLWIDTH` waiver の範囲内に限る。高DPIの視覚検査・対象別
Robot操作・モデル／Undo検査は省略しない。

Use `run_microproject.ps1` when you want to reuse an existing `installDist` output or capture logs. Use `run_microproject_clean.bat` when you want the safest one-step clean rebuild and launch.

## Quick Checks

- Confirm the installed app layout was refreshed recently.
- Confirm the title bar and UI reflect the latest source change.
- If a fix appears missing, verify that the executable came from `modules/microproject_ui/build/install/microproject_ui`, not an older local copy.

## SpotBugs Static Analysis

SpotBugs 6.4.8 is integrated for `microproject_core`, `microproject_exchange`, and `microproject_application` modules. The other modules (`microproject_ui`, `microproject_contrib`, `microproject_reports`, `microproject_ribbon`) have SpotBugs disabled.

Run SpotBugs on main sources:

```powershell
.\\gradlew.bat spotbugsMain --console=plain
```

This runs with `effort=MAX`, `reportLevel=HIGH`, and uses a baseline of the 44 existing High findings (stored in `config/spotbugs/main-baseline.xml`). Excluded bug types: `EI_EXPOSE_REP`, `EI_EXPOSE_REP2`, `MS_SHOULD_BE_FINAL` (filtered via `config/spotbugs/exclude.xml`).

New High-severity findings not in the baseline will fail the build. The `spotbugsMain` task is wired into the `check` task, so `./gradlew.bat build` includes SpotBugs verification.

Reports are generated at:
- `modules/*/build/reports/spotbugs/main.html`
- `modules/*/build/reports/spotbugs/main.xml`

## Notes For Codex

When you are asked to "build and run" or to validate a UI fix, use the installed app layout created by `installDist`. If the user reports that a fix "did not take," check whether the run was done from stale `build/install` output before assuming the source change failed.

### Windows配布候補と同じMSIを検証する（公開操作なし）

既存の `qa/windows-candidate-*` PRのビルドは従来どおり `RebuiltCandidate` であり、コミットやUI JARが一致しても配布予定MSIと同じバイト列の証明ではありません。配布判断には次の `Distribution` モードを使います。使い捨ての **GitHub-hosted Windows x64** ジョブ専用です。手元のWindowsやself-hosted環境では実行せず、環境変数でホスト判定を上書きしないでください。

安定版の Release ワークフローは、Windowsのパッケージ作成直後にソースSHAとMSI・ZIPのSHA-256を記録し、配布名にしたそのファイルを `Distribution` モードで検証してからアップロードします。公開ジョブでもダウンロード後の最終配布ファイルをその記録と照合します。結果はワークフローの `windows-distribution-evidence-<run-id>` から確認できます。下記の手順は配布候補を単独で調べる場合に使用します。

1. 信頼できる候補作成記録から **候補コミットとMSIの期待SHA-256** を取得します。候補コミットをチェックアウトし、JDK 25（`java`、`javac`、`jar`）を用意します。
2. 同じ候補のMSI・ポータブルZIP・期待UI JARをランナーのローカルファイルとして用意します。受け取ったMSIをその場でハッシュして期待値にしたり、同じコミットを再ビルドしたMSIを代用したりしないでください。以下の環境変数は信頼済みのジョブで値を設定します。このスクリプトはダウンロード、配布、Release・Pagesの更新を行いません。

```powershell
# CANDIDATE_SHA: 候補作成記録の40桁Git SHA。このSHAが現在のcheckoutであることも検査する。
# DISTRIBUTION_MSI_SHA256: 同じ記録から独立に取得した64桁の期待値。
# DISTRIBUTION_ZIP_SHA256: 同じ記録から取得した、ポータブルZIPの64桁の期待値（大文字）。
# DISTRIBUTION_MSI_PATH / CANDIDATE_ZIP_PATH / CANDIDATE_UI_JAR_PATH: 用意した実ファイル。
$evidence = Join-Path $env:RUNNER_TEMP ('distribution-evidence-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $evidence -ErrorAction Stop | Out-Null
.\.github\scripts\test-windows-candidate-packages.ps1 `
  -DistributionMsiPath $env:DISTRIBUTION_MSI_PATH -ExpectedMsiSha256 $env:DISTRIBUTION_MSI_SHA256 `
  -ZipPath $env:CANDIDATE_ZIP_PATH -ExpectedZipSha256 $env:DISTRIBUTION_ZIP_SHA256 `
  -RequireCanonicalAutoRecovery -RequireBackwardPlan `
  -ExpectedUiJar $env:CANDIDATE_UI_JAR_PATH -EvidenceDirectory $evidence
```

`msi-identity.json` の `mode=Distribution`・`comparison=matched` は **MSIのバイト一致だけ** を示します。アプリの合格ではありません。現行MPOについては `journey-new-first.json` と `journey-new-second.json` の期待値比較・成功、および `journey-new-restart.json` の終了・別プロセス再起動の証跡を確認します。配布モードと再ビルドの両方で、旧MPOの隔離コピーと新規作成の両ケースを必ず実行します。旧MPOでは `journey-legacy-first.json` と `journey-legacy-second.json` の日程、CCPM、原本のSHA-256、別名保存先の再読込結果、および `journey-legacy-restart.json` のプロセス交代を確認します。上の2つの指定で、自動回復の後の保存（`journey-canonical2719-*.json`）と、逆算の計画（`journey-backward-*.json`、[確認内容](windows-installed-backward-audit.md)）も実行します。安定版の Release ワークフローも同じ指定です。いずれかが失敗した場合は公開できません。最後にポータブルZIPの起動結果、後片付け、スクリプト全体の終了結果も区別して確認してください。

各ケースで保存直後と再読込後の `meta.xml` と `META-INF/manifest.xml` の両方を固定の現行形式（2.0）と照合します。再起動後は新たな基準を採らず、最初の保存で記録したSHA-256と、開く前・後のファイルを比較します。
