# Issue #1508 — ScheduleWindow focused contract

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1508
Contract frozen at: 2026-11-29, issue body and comments (no comments)
Baseline HEAD: `e33009f301996bc515c4c8f2d1588250f6397724`
Baseline working tree: clean; existing PR #1592 was continued after review

## Goal and scope

Document the existing ScheduleWindow contract and preserve schedule, slack, constraint, and deadline behavior.

Out of scope: schedule-rule interface refactoring, task responsibility/dependency command boundaries, MPO/POD contract changes, other #1441 classifications.
Blockers: required checks for PR #1592 on the integrated candidate.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | TaskScheduleTest checks existing schedule dates, slack, deadline | pass | Integrated candidate focused run passed |
| A2 | TaskDependencyInvalidationTest checks recalculation after dependency changes | pass | Integrated candidate focused run passed |
| A3 | ScheduleServiceConstraintTest checks existing constraints | pass | Integrated candidate focused run passed |
| A4 | Core tests pass and schedule output does not change | pass | Full core suite passed; reviewed source diff is documentation-only |
| A5 | At most 10 changed files; source inventory and diff check pass | pass | 3 files total; inventory exit 0; diff check empty |

## Current slice

**Next slice:** Push this reviewed candidate and wait for required hosted checks.
**Done when:** Required checks pass on the pushed candidate SHA, then merge PR #1592 and confirm issue closure.
**Then:** Merge PR #1592 and confirm issue closure.

## Remaining blockers

- Required hosted checks on the final pushed candidate SHA are pending.

## Latest evidence

- Tests/build: Focused issue command passed; full `:microproject_core:test` passed in 54s; source inventory passed; `git diff --check` empty. Review correction changes documentation only.
- Physical GUI/manual: Not applicable; no GUI route changed.
- CI: Pending push of the final candidate.
