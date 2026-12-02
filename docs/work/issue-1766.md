# Issue #1766 — preserve automatic task scheduling on date/duration edits

State: LOCAL VERIFICATION COMPLETE
Issue: https://github.com/tetsuji16/microProject/issues/1766
Contract frozen at: 2026-12-02, issue body rev `6edd13b21`; no comments
Integrated base: `40fb85c7a` (merged #1771 / #1768; automatic finish behavior remains this issue's scope)
Baseline HEAD: `6edd13b2116e43615126373efcdd1bc994bc672d`
Baseline working tree: clean isolated worktree `issue/1766-preserve-auto-scheduling`

## Goal and scope

Preserve automatic schedule mode while duration or finish date is committed for an unassigned task, keep duration/finish and affected constraints consistent with the work calendar, and propagate predecessor changes through dependent tasks and summary parents.

Out of scope: manual scheduling behavior changes, manual pin semantics (#1768), new MPO format behavior (#1769), parser changes, Gantt drag input changes, file-format changes.
Blockers: Required checks are recorded on the pull request.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| C1 | Unassigned automatic duration/finish edits preserve automatic mode and correct calendar dates; real assignments and manual tasks preserve existing rules | verified | core tests + physical Finish entry |
| C2 | Reproduction duration edit followed by predecessor drag recalculates B/C and summary P; table and Gantt agree; two FS links persist | verified | physical Robot journey |
| C3 | One Undo/Redo per operation restores dates, duration, mode, constraints and dependent state; MPO reload preserves calculation, mode, links, hierarchy | verified | core and GUI tests |
| C4 | Record pre-fix failure and post-fix pass; all issue verification commands pass | verified | logs below; checklist passed |
| C5 | build and GUI acceptance pass | pending | required remote CI after publication |

## Current slice

**Done:** test-first added automatic duration/finish coverage; the pre-fix focused command failed both new automatic-mode cases. Fixed unassigned automatic duration edits to keep scheduler-owned dates and recalculate; fixed unassigned automatic Finish edits to update the finish constraint and recalculate while retaining automatic mode. Assigned and manual branches remain covered.
**Integrated:** Finish undo/redo uses #1771's `DefaultNodeModel` / `ProjectTaskSnapshot` exact-state contract. This issue does not add another Finish history snapshot.
**Done:** exact Robot acceptance command passed. No local GUI work remains.

## Remaining blockers

- C1: focused tests pass; assigned and manual coverage remains unchanged. Robot Finish entry passes.
- C2-C3: physical A→B→C / summary P journey, one Undo/Redo, table/Gantt agreement, two FS links, and MPO reload pass.
- C4: baseline failed in two new automatic-mode tests; final focused, core+UI, exact GUI and checklist checks pass.
- C5: remote `build` and `GUI acceptance` are pending on the published PR.

## Latest evidence

- Issue body/comments reviewed: current body has all three required sections; comments: none.
- Open PR check: `gh pr list --state open --json number,title,statusCheckRollup` returned `[]`.
- Baseline repro: `:microproject_core:test --tests "com.microproject.model.task.TaskSheetScheduleWorkflowTest" --console=plain` → 21 tests, 2 expected failures (`unassignedAutomaticDuration...`, `unassignedAutomaticFinish...`), pre-fix log `%TEMP%\1766-pre-fix-focused-20261202.log`.
- Final focused after FNET single-update and redundant-pin cleanup: `:microproject_core:test --tests "com.microproject.model.task.TaskSheetScheduleWorkflowTest" --console=plain --max-workers=2` → 22 tests, 0 failures; `%TEMP%\1766-focused-final-20261202.log`.
- Core + UI: `:microproject_core:test :microproject_ui:test --console=plain` → 3,761 tests, 0 failures, 7 skipped; `%TEMP%\1766-core-ui-final-20261202.log`.
- GUI source compile: `:microproject_ui:compileGuiTestJava --console=plain` → BUILD SUCCESSFUL; `%TEMP%\1766-gui-chain-compile-final2-20261202.log`.
- Exact physical GUI command: `:microproject_ui:guiTest --tests "com.microproject.ui.view.spreadsheet.common.TaskDateDependencyGuiAcceptanceTest" --tests "com.microproject.ui.view.views.GanttBarDateDragGuiAcceptanceTest" --max-workers=1 --console=plain` → 54 tests, 0 failures; `%TEMP%\1766-gui-final-20261202.log`; XML confirms 39 + 15 test methods including both named regressions.
- First GUI diagnostics: `%TEMP%\1766-gui-exact-retry-20261202.log` recorded two fixture assertion failures (Finish date expectation and use of bar handle as bar start); corrected fixture passes exact rerun. Earlier exact attempt `%TEMP%\1766-gui-exact-20261202.log` stopped at duplicate journey annotation during Gradle configuration; annotation corrected before successful run.
- Physical Robot/manual: passed.
- Remote CI: recorded on the pull request.
