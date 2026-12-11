# Issue #2124 — Team Planner preserves assignment handover

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2124
Contract frozen at: 2026-12-11, issue body read; no comments
Baseline HEAD: `448b0e26f5f4bff305c6cd2d8be4919bcde73d4c`
Baseline working tree: clean in isolated worktree

## Goal and scope

Compare ordinary assignment replacement and Team Planner row movement for recorded and unrecorded work, including a destination that requires automatic overallocation avoidance; retain co-assignees and one-step Undo/Redo.

Out of scope: Team Planner layout/overallocation display changes, broad replacement-calculation changes.
Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Multiple-assignee task: actual/no-actual replacement and vertical move agree on actuals, remaining work transfer, and one Undo; include auto-avoid destination scenario if part of same handover contract | focused core evidence | `TeamPlannerServiceTest.automaticOverallocationAvoidanceOnFreeRowMatchesOrdinaryReplacement` (actuals on/off), `unrecordedMoveWithDifferentDestinationCalendarRollsBackWithoutNotificationsWhenTaskCannotShift`; 59+36 tests pass |
| A2 | build and GUI acceptance | open | GUI suite incomplete: 8 failures, then stalled and was stopped; exact-candidate CI pending |

## Current slice

**Next slice:** refresh from current master, commit and push the reviewed slice, then wait for exact-head CI.
**Done when:** focused tests establish ordinary replacement equivalence, Undo/Redo, and rejection rollback without observable document/notification/lease side effects for a mismatch calendar with no feasible slot.
**Then:** resolve the full GUI acceptance result; do not claim closure while the required gate is failing or incomplete.

## Remaining blockers

- GUI acceptance: local run had 8 failures before stalling; classify and resolve failures on the exact candidate or identify unrelated baseline failures with evidence.
- Exact-candidate CI evidence.

## Latest evidence

- `.\gradlew.bat :microproject_core:test --tests "*TeamPlannerServiceTest" --tests "*AssignmentServiceTest" --rerun-tasks --console=plain` → BUILD SUCCESSFUL; 59 TeamPlannerServiceTest and 36 AssignmentServiceTest cases, 0 failures.
- `.\gradlew.bat :microproject_ui:guiTest --console=plain` → earlier baseline run: 8 failures and then stalled in `NewProjectCalendarDefaultsGuiAcceptanceTest.physicalFileNewAndNoDialogUseTheSessionSnapshotInsteadOfTheActiveDocument`; interrupted. This is not candidate evidence.
- Team Planner physical Robot route passed in `%TEMP%\2124-gui.log` on the pre-fix master baseline, not on the current candidate. A later local physical attempt was blocked before dispatch by desktop contention at 2026-12-11 23:24 JST (foreground PID 21660 overlapped test bounds); no retry was run.
- `git diff --check` → empty.
- Base: `fdff16403`; candidate: `d3e5dcfe119915727b78205fcf494ea810647cb9`.
- CI: pending.
