# Issue #1796 — Timesheet completion columns

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1796
Contract frozen at: 2026-12-03, issue body
Baseline HEAD: `7c95b68c019a436502018c16c5b51456341a8bcf`
Baseline working tree: clean isolated worktree

## Goal and scope

Use one resolved column array for timesheet display and editing. Fall back to the completion columns for unknown saved names.

Out of scope: submission/approval, schedule calculations, MPO/POD/MPP formats.
Blockers: final hosted physical Japanese and English GUI evidence.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | default, ID, display name, unknown setting resolve | pass | focused core test, final SHA pending |
| A2 | exact eight columns and no Field SEVERE on render | pending | baseline failed locally and hosted; final SHA pending |
| A3 | Escape preserves view, work and Undo state | pending | existing Robot assertions, final SHA pending |
| A4 | display and edit use same array | pass | TimesheetEntryPane stores one resolved array |
| A5 | regression fails before and passes after fix | pending | baseline 7c95b68c0 reproduced; final rerun pending |
| A6 | required PR CI | pending | no PR yet |

## Current slice

**Next slice:** Run final source-compiling core/UI tests, inventory and diff checks.
**Done when:** Local tests and final-SHA physical Japanese/English route pass.
**Then:** Prepare checklist, open one PR and wait required checks.

## Remaining blockers

- Final candidate local/hosted Robot verification and PR checks.

## Latest evidence

- Tests/build: focused core regression and `compileGuiTestJava` passed before small shared-cache extraction; rerun at final SHA pending.
- Physical GUI/manual: baseline `e0d1eaacc` displayed ACWP/BAC/BCWP instead of completion columns. Local JUnit 1 failed, 0 skipped. Hosted run 47083573934/job/144173579261 recorded 10 Field SEVERE events and failed the same assertion. Final candidate pending.
- CI: pending.
