# Issue #1765 — Task Inspector from assignment rows

State: LOCAL VERIFICATION COMPLETE
Issue: https://github.com/tetsuji16/microProject/issues/1765
Contract frozen at: 2026-12-02; body and comments read (no comments)
Baseline HEAD: `40fb85c7aa9f45894322e89c0c6a38ad3ef22327`
Test-first commit: `02547b4bdd5129e7842d7b2e065b01d4cc0f9a96`
Implementation commit: `1df64f17b25cd32e49fa0b46ff8e5c29024967a8`

## Goal and scope

Resolve a selected task-usage assignment to its owning task consistently for Inspector enablement, first display, selection updates, and diagnostics refresh. Preserve row selection and keep the operation read-only.

Out of scope: Inspector layout, assignment dialog editing, file formats, broad ribbon audit (#769).
Blockers: Required checks are recorded on the pull request.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Assignment row physically opens Inspector with parent task/date/predecessor information | pass | `physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors`; SHA `1df64f17b`; final GUI log |
| A2 | Inspector follows second assignment and direct task; no target returns prompt | pass | same Robot test; `taskInspectorFollowsAssignmentAndTaskSelectionsWithoutMutatingTheProject` |
| A3 | Assignment selection, dates, dirty state and Undo history unchanged | pass | headless + physical assertions; no schedule/save/undo mutation |
| A4 | Pre-fix failure, post-fix success, listed commands | pass | pre-fix expected null target; focused/full UI tests and Robot pass |
| A5 | build and GUI acceptance | open | required pull request checks pending |

## Current slice

**Next slice:** pull request and required CI.
**Done when:** both required checks pass on the exact PR head.
**Then:** close the issue upon merge.

## Remaining blockers

- `build` and `GUI acceptance` on the eventual PR head.

## Latest evidence

- Pre-fix regression at baseline `40fb85c7a`: expected `Ribbon Task`, actual null; 1 test, 1 failure. Log: `prefx-RibbonButtonBehaviorTest-taskInspectorAssignments-attempt2.log`.
- Focused UI test at current tested source: `:microproject_ui:test --tests com.microproject.ui.frame.RibbonButtonBehaviorTest --console=plain` passed; 69 tests, 0 failures, 0 skipped. Log: `06-RibbonButtonBehaviorTest-after-refresh-assertions.log`.
- Full UI test at current production and unit-test source: `:microproject_ui:test --console=plain` passed; 2,104 tests, 0 failures, 4 skipped. Log: `07-microproject_ui-test-final-headless.log`.
- Physical GUI at `1df64f17b`: `physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors` passed; 1 test, 0 failures, 0 skips; no foreground overlap. Log: `03-TaskInspector-physical-GUI-final3.log`.
- `:microproject_ui:compileGuiTestJava --console=plain` passed after test updates. `git diff --check` and `git diff --cached --check` produced no output.
- `python scripts/check_pr_checklist.py --body-file pr-body.md --issue-body-file issue-1765-body.md` → OK (5 completion criteria).
