# Issue #1765 — Task Inspector from assignment rows

State: LOCAL VERIFICATION COMPLETE
Issue: https://github.com/tetsuji16/microProject/issues/1765
Contract frozen at: 2026-12-02; body and comments read (no comments)
Baseline HEAD: `40fb85c7aa9f45894322e89c0c6a38ad3ef22327`
Test-first commit: `02547b4bdd5129e7842d7b2e065b01d4cc0f9a96`
Implementation commit: `1df64f17b25cd32e49fa0b46ff8e5c29024967a8`
Per-document follow-up commit: `244b7281b2c8c81b8ad0bc783b06c02899d6bf85`

## Goal and scope

Resolve a selected task-usage assignment to its owning task consistently for Inspector enablement, first display, selection updates, and diagnostics refresh. Scope selection to the owning document so a second open project cannot redirect it. Preserve row selection and keep the operation read-only.

Out of scope: Inspector layout, assignment dialog editing, file formats, broad ribbon audit (#769).
Blockers: Required checks are recorded on the pull request.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Assignment row physically opens Inspector with parent task/date/predecessor information | pass | `physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors`; SHA `244b7281b`; final GUI log |
| A2 | Inspector follows second assignment and direct task; no target returns prompt | pass | same Robot test; headless `taskInspectorFollowsAssignmentAndTaskSelectionsWithoutMutatingTheProject` and `taskInspectorRefreshUsesOwningDocumentSelection` |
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
- Focused UI test at current tested source: `:microproject_ui:test --tests com.microproject.ui.frame.RibbonButtonBehaviorTest --console=plain` passed; 70 tests, 0 failures, 0 skipped. Log: `11-RibbonButtonBehaviorTest-final.log`.
- Full UI test at current production and unit-test source: `:microproject_ui:test --console=plain` passed; 2,105 tests, 0 failures, 4 skipped. Log: `10-microproject_ui-test-final-per-frame.log`.
- Physical GUI on candidate `244b7281b`: `physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors` passed; 1 test, 0 failures, 0 skips; no foreground overlap. Log: `15-TaskInspector-physical-GUI-final-per-frame.log`.
- `:microproject_ui:compileGuiTestJava --console=plain` passed after test updates; log: `12-compileGuiTestJava.log`. The PR checklist on `%TEMP%/microproject-1765-pr-body.md` passed against the saved issue body; log: `14-checklist.log`. `git diff --check` produced no output.
- `python scripts/check_pr_checklist.py --body-file %TEMP%/microproject-1765-pr-body.md --issue-body-file issue-1765-body.md` → OK (5 completion criteria); log: `14-checklist.log`.
