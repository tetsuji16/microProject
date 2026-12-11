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
| A2 | GUI new-project path completes on EDT and model/view are verified | open | GUI run reaches later scenario; failed at unrelated backward-date assertion, logs/stacks retained under `modules/microproject_ui/build/reports/guiTest-artifacts/runs/NewProjectCalendarDefaultsGuiAcceptanceTest/` |
| A3 | Startup file admission and temp cleanup existing tests pass | pass | StartupFactoryCommandStateTest (7 tests); TemporaryWorkspaceTest (13 tests); UI suite pass |
| A4 | build and GUI acceptance pass | open | Full build passes when child JVM UTF-8 is set; GUI class has two failures; CI pending |

## Current slice

**Next slice:** review the isolated GraphicManager gate fix and its unit evidence; retain GUI failures as unmet scope because they do not reproduce the gate wait in captured stacks.
**Done when:** reviewed `Refs #2319` draft records passed gate/queue/cleanup coverage and exact GUI/full-build blockers without claiming A2/A4.
**Then:** owner resolves A2 GUI model/view evidence and required CI before closing.

## Remaining blockers

- A2: complete the new-project GUI route with model and view assertions passing; investigate the backward-date model result separately if it remains reproducible.
- A4: successful required build and GUI acceptance checks on the PR candidate.

## Latest evidence

- Baseline: origin/master `56247dd2d`; isolated worktree; main checkout modifications untouched.
- Pre-fix: `.\gradlew.bat :microproject_ui:test --tests "*StartupFactoryCommandStateTest" --console=plain` failed only `initializationWaitReturnsBeforeInitializationBegins`; post-fix same command passed (7 tests).
- Post-fix: `.\gradlew.bat :microproject_ui:test --console=plain` passed; `.\gradlew.bat :microproject_application:test --tests "*TemporaryWorkspaceTest" --console=plain` passed (13 tests); inventory and `git diff --check` passed.
- GUI: `.\gradlew.bat :microproject_ui:guiTest --tests "*NewProjectCalendarDefaultsGuiAcceptanceTest" --console=plain` failed in backward date model assertion (forward remained true) and a separate visible failed-save message assertion. Captured `edt-stall-1..4.txt` for the first case; none contains `GraphicManager.waitInitialization`. Test executor remained alive after both failures; wrapper was interrupted after artifacts were saved. No desktop contention marker was emitted.
- Full build: `.\gradlew.bat build --console=plain` failed on core `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite` because a child JVM output marker was not recognized; parent confirmed Windows child-JVM encoding mismatch as a known cause. Re-running with `$env:JDK_JAVA_OPTIONS='-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8'` passed: BUILD SUCCESSFUL in 4m32s.
- CI: not run yet.
