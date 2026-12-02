# Issue #1769 — MPO preserves pending duration rule

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1769
Contract frozen at: 2026-12-02, current issue body
Baseline HEAD: `da9f8e170`
Test-first commit: `df8b39c65`
Implementation HEAD: working candidate after `df8b39c65`
Baseline working tree: clean isolated worktree

## Goal and scope
Persist `durationPinnedByScheduleEdit` in existing MPO v1 task schedule records, keyed by serialized task UID. Missing fields default false. Verify task-sheet Finish behavior and the one-use rule across MPO reload.

Out of scope: MPP, POD, external MSPDI, broad scheduling changes, Finish edit Undo.
Blockers: parent integration and required hosted checks

## Acceptance
| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Reload then Finish 06/15 yields start 06/12 08:00, finish 17:00, Duration 2d like no-save control | pass | Physical Robot `robotDurationRuleSurvivesMpoReloadAndIsConsumedOnce` |
| A2 | Pin consumed once; second Finish edit recalculates Duration; unrelated task and dependency preserved | pass | Exchange test and Robot journey, two MPO cycles |
| A3 | Old fixture with absent key loads, default false | pass | `MpoHistoricalFixtureTest.missingTaskScheduleEntryAndCalendarFieldsFallBackToMspdi` |
| A4 | Pre-fix failure and required commands recorded | pass | Red test commit; focused and full test commands below |
| A5 | build and GUI acceptance | pending | Hosted CI after parent integration |

## Latest evidence
- Pre-fix: exact focused test failed as expected because the MPO task schedule record lacked the true per-task optional field. Output: `expected: <true> but was: <false>`.
- Focused Exchange: `:microproject_exchange:test --tests "com.microproject.exchange.MpoProjectDatesRoundTripTest" --tests "com.microproject.exchange.MpoHistoricalFixtureTest" --console=plain` BUILD SUCCESSFUL.
- Full headless: `:microproject_core:test :microproject_exchange:test :microproject_ui:test --console=plain` BUILD SUCCESSFUL; core 1,656 (3 skipped), exchange 455, UI 2,106 (4 skipped), total 4,217, zero failures/errors.
- Physical GUI: exact `:microproject_ui:guiTest --tests "com.microproject.ui.view.spreadsheet.common.TaskDateDependencyGuiAcceptanceTest" --max-workers=1 --console=plain` BUILD SUCCESSFUL, 39 tests, zero failures/errors/skips. The acceptance journey saved/reopened twice, checked the pin's first-use consumption, second Finish edit, other task dates/mode and dependency.
- GUI source: `:microproject_ui:compileGuiTestJava --console=plain` BUILD SUCCESSFUL.
- `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` passed.
- `git diff --check` passed. PR checklist checker prints `OK` for all five issue criteria.
- Hosted CI: no PR yet.
