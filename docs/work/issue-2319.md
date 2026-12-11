# Issue #2319 — 初期化開始前に新規プロジェクト画面が待機し続ける

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2319
Contract frozen at: 2026-12-12, issue body fetched from GitHub
Baseline HEAD: `56247dd2ddd925c59bb2b075e95d656dc82c32e7`
Baseline working tree: clean isolated worktree; main checkout has unrelated user edits

## Goal and scope

Restore the initialization gate contract: waiting before initialization starts returns immediately; waiting after begin blocks until finish; interruption returns with interrupt status retained. Preserve startup file queue and cleanup ordering and verify the affected new-project GUI route.

Out of scope: unrelated GUI failures and #2124 ownership changes.
Blockers: none known

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Before begin returns; after begin waits until finish; interrupt flag preserved, tested | pass | `56247dd2d`, StartupFactoryCommandStateTest (7 tests), pre-fix failure captured |
| A2 | GUI new-project path completes on EDT and model/view are verified | open | Local specified class run failed two Robot/model assertions; each method passes in an isolated hosted-Windows focused run (48815444341, 48816501872), but this is not a substitute for the local command. Retry is currently blocked by two visible Settings windows covering most of the desktop. |
| A3 | Startup file admission and temp cleanup existing tests pass | pass | StartupFactoryCommandStateTest (7 tests); TemporaryWorkspaceTest (13 tests); UI suite pass |
| A4 | build and GUI acceptance pass | open | Full build passes when child JVM UTF-8 is set; PR GUI acceptance/Ubuntu/Windows checks pass; macOS runner first attempt cancelled before steps and one retry is in progress |

## Current slice

**Next slice:** after the desktop is clear, rerun the issue-specified full GUI class once and inspect the direct Robot state after clicks if it fails again.
**Done when:** the local full GUI command passes its model/view assertions and the macOS build check finishes on the exact PR head.
**Then:** update the `Refs #2319` PR evidence; only consider closing after A2/A4 pass.

## Remaining blockers

- A2: complete the new-project GUI route with model and view assertions passing; investigate the backward-date model result separately if it remains reproducible.
- A2 retry blocked by desktop contention: two visible Settings windows occupy most of the 2560x1440 display. Do not move or close them; rerun only once the desktop is clear.
- A4: finish macOS build retry and confirm all required checks on the PR candidate.

## Latest evidence

- Baseline: origin/master `56247dd2d`; isolated worktree; main checkout modifications untouched.
- Pre-fix: `.\gradlew.bat :microproject_ui:test --tests "*StartupFactoryCommandStateTest" --console=plain` failed only `initializationWaitReturnsBeforeInitializationBegins`; post-fix same command passed (7 tests).
- Post-fix: `.\gradlew.bat :microproject_ui:test --console=plain` passed; `.\gradlew.bat :microproject_application:test --tests "*TemporaryWorkspaceTest" --console=plain` passed (13 tests); inventory and `git diff --check` passed.
- GUI local: `.\gradlew.bat :microproject_ui:guiTest --tests "*NewProjectCalendarDefaultsGuiAcceptanceTest" --console=plain` failed in backward date model assertion (forward remained true) and a separate visible failed-save message assertion. Captured `edt-stall-1..4.txt`; no stack enters `waitInitialization`. Test executor remained alive after both failures; wrapper was interrupted after artifacts were saved. No contention marker was emitted then. A fresh pre-retry probe now finds two visible Settings windows over most of the screen, so no local retry was made.
- Focused hosted Windows diagnostics, tested production-code SHA `2c0e1e378`: `physicalFileNewAndNoDialogUseTheSessionSnapshotInsteadOfTheActiveDocument` passed 1/1 in run [48815444341](https://github.com/tetsuji16/microProject/actions/runs/48815444341); `realSetAsDefaultAndCancelSurvivesFreshJvmThenPhysicalNew` passed 1/1 in [48816501872](https://github.com/tetsuji16/microProject/actions/runs/48816501872). These prove isolated focused Robot/model paths pass on the hosted desktop; they do not replace the failed local full-class command.
- Full build: `.\gradlew.bat build --console=plain` failed on core `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite` because a child JVM output marker was not recognized; parent confirmed Windows child-JVM encoding mismatch as a known cause. Re-running with `$env:JDK_JAVA_OPTIONS='-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8'` passed: BUILD SUCCESSFUL in 4m32s.
- Required CI on PR #2323: GUI acceptance, Ubuntu build, Windows build, and checklist passed. Initial macOS job was cancelled with zero steps after a 15-minute runner wait; one job-only retry (ID 150095348227) is in progress as of 2026-12-12. PR remains draft.
