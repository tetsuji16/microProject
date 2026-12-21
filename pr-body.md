## Summary

- Issue: Closes #2862
- What changed and why: `Save-GuiFailureScreenshot` keeps the full virtual-screen capture only when `GITHUB_ACTIONS` is `true`. On other machines it captures only the visible, non-minimized windows of the Java processes below the gate process the script started (found with `EnumWindows`, `GetWindowThreadProcessId`, `IsWindowVisible`, `GetWindowRect`), one PNG per window, and nothing when there is none. The foreground window's process name and PID are logged as text; its title is logged only on the hosted runner (`GITHUB_ACTIONS` is `true`), because titles of other applications can contain personal text. This narrows the issue's step 3 for privacy. On a gate timeout the screenshot is now taken before the process tree is killed, so the windows still exist.

## Verification

- [x] `[Parser]::ParseFile('.github/scripts/run-gui-acceptance.ps1')` → 0 parse errors (powershell.exe; pwsh is not installed)
- [x] Harness calling the extracted functions with a Java Swing window started by the harness (`GITHUB_ACTIONS` unset): `local-case.failure.window1.png` 320x200 (that window only); with no target window: no image and the log line "No screenshot for none-case: no visible window ..."; the image was deleted afterwards
- [x] `git diff --check` is empty.

## Completion criteria

- [x] `GITHUB_ACTIONS` が `true` でないとき、`Save-GuiFailureScreenshot` が試験対象のプロセスのウィンドウの範囲だけを撮る → harness: 320x200 image of the Java test window only
- [x] 対象のウィンドウがないときは画像を作らず、ログに理由を出す → harness: no file created, log line "No screenshot for none-case: no visible window of the GUI test Java process (GITHUB_ACTIONS is not true)."
- [x] ホストの CI では、今と同じ全体の画像が保存される → the `$script:isGitHubActions` branch uses the same `VirtualScreen` capture and file name `<label>.failure.png`; not run locally to avoid capturing the desktop
- [x] スクリプトの構文の確認が通る → ParseFile reports 0 errors
- [ ] PR の `build` と `GUI acceptance` が通る

## Risk / remaining work

- `.\gradlew.bat :microproject_ui:guiTest --tests "*AssignmentInformationGuiAcceptanceTest"` did not finish locally while other agents used the desktop; the hosted `GUI acceptance` check runs this script.
- The hosted-runner path is unchanged in behavior and file name but could not be exercised locally without a desktop capture.
