# Issue #409 — Revisioned task view updates

State: READY TO CLOSE after the CI of the final slice
Issue: https://github.com/tetsuji16/microProject/issues/409
Contract frozen at: 2026-12-12, body and the 2026-12-02, 2026-12-03 and 2026-12-12 follow-ups
Baseline HEAD: `cd7744141`
Baseline working tree: clean

## Goal and scope

Keep the task table and Gantt on one committed project revision and reject stale publications, for every writer.

Out of scope: rollback of a failed command (#410), immutable values in the views (#411).
Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Per-project revisions advance on committed changes only | pass | `ProjectMutationStateTest` |
| A2 | Off-EDT bursts coalesce; stale, out-of-order, closed or rebound updates are discarded | pass | PR #1773, `CoalescedEdtDispatchTest`, `ViewNodeModelCacheLifecycleTest` |
| A3 | Table and Gantt install one revision in one event thread update, with the same rows, through structural edits, Undo/Redo and a closed view | pass | `TableGanttPublicationTest` |
| A4 | Changes made outside a command are collected into a revision and a change set | pass | `ProjectPublicationRevisionTest`, `ProjectWriterInventoryTest` |
| A5 | Every writer is inventoried, with import, subprojects and Undo/Redo | pass | `ProjectWriterInventoryTest`; subprojects PR #1803; external refresh `CollaborationConflictTest`; an import builds the project before a view is bound |
| A6 | No schedule fact is published with revision -1 after a commit | pass | `ProjectPublicationRevisionTest.aCommandAnnouncesTheFinishedScheduleWithOneRevision`, `CollaborationConflictTest` |

## Current slice

**Next slice:** none; close after CI.
**Done when:** `build` and `GUI acceptance` pass on the pull request.
**Then:** #410.

## Remaining blockers

- none

## Latest evidence

- Full core, application, exchange and UI unit tests on Linux with JDK 25; see the pull request.
- Before the change, `[-1, 3, -1, -1, -1]` was published by an external refresh, and a background recalculation could wait for a command that waited for it.
