# Issue #1904 — assignment unit display format (investigation)

State: OPEN (investigation complete, awaiting owner decision)
Issue: https://github.com/tetsuji16/microProject/issues/1904
Contract frozen at: 2026-12-05 (issue body)
Baseline HEAD: `6e10eaf4e`
Baseline working tree: clean apart from pre-existing `worktrees/*` submodule notices

## Goal and scope

Determine how the assignment-unit display format (percentage vs decimal) is
decided today, and decide whether a project option is needed.

Out of scope: code changes in this issue.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | How the display format is decided is recorded as a comment | pass | issue comment |
| A2 | Whether to add an option is recorded as a comment | pass | issue comment |
| A3 | Child issues exist when the option is to be added | n/a | owner decision: no option in this issue; see comment |

## Finding

Fixed by the field declaration, not by an option. `Field.assignmentUnits`
(`configuration.xml` L365-366) is declared `percent="true" readOnly="true"`.
`SpreadSheetColumnModel` (L278-281) therefore installs `PercentRenderer` /
`PercentEditor`, which use `PercentFormat`. Values are stored as a fraction
(`MpxAssignmentConverter` L102 divides MSPDI `Units` by 100), so the display is
always a percentage and the cell is never editable directly.

`ScheduleOption` has no assignment-unit field. Its `workUnit` field
(`getWorkUnit()`, set through `setEffortDisplay(...)`) is the work-duration
display unit used by `DurationFormat` / `DurationDefaults`, not the assignment
unit format. `no ScheduleOption` consumer exists in the UI, so no Options
dialog reads it either.

## Current slice

**Next slice:** owner decides on the child issue for an option
(`Show assignment units as: Percentage / Decimal`).
**Done when:** owner approves or rejects it.
**Then:** close this investigation issue.

## Remaining blockers

- A3 depends on the owner's decision; no implementation is started here.
