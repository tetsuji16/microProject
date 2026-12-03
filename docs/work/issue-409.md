# Issue #409 — Revisioned task view updates

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/409
Contract frozen at: 2026-12-03, body and the 2026-12-02 follow-up
Baseline HEAD: `59ac1f37479d9587c6e23a279c9798d4cdf50f07`
Baseline working tree: clean isolated worktree

## Goal and scope

Keep the task table and Gantt on one committed project revision and reject stale publications. Complete the remaining legacy writer inventory and verify publication through the normal application paths.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Per-project revisions advance on committed changes | Existing | `ProjectMutationStateTest` |
| A2 | Off-EDT update bursts coalesce, and stale, out-of-order, closed, or rebound cache updates are discarded | Existing | PR #1773 and `ViewNodeModelCacheLifecycleTest` |
| A3 | A task table and Gantt install the same revision before either view notifies listeners | Existing coverage | `ViewNodeModelCacheLifecycleTest`, with structural writers still to verify |
| A4 | Legacy change accumulation and writer coverage include import, subprojects and Undo/Redo | In progress | The registered/newly loaded child attachment and the unconsumed hierarchy notifications now use the project publication batch. Initial import builds data before attaching views. Undo/Redo already enters the project mutation boundary. Auditing other legacy writers remains open. |

## Current slice

**Integrated slice:** Batch the master update for both linked-child attachment paths. Defer hierarchy refreshes during project commands to the existing schedule observer batch.
**Done when:** Linked-child attachment publishes once at the committed parent revision. The listener observes the attached outline and OPEN status. After deletion, both task views observe the deleted row absent only at the committed revision.
**Then:** Audit the remaining legacy writers, including external dependency resolution during subproject open or refresh.

## Remaining blockers

- Unverified writers and legacy event accumulation remain within #409.
- The candidate CI checks remain pending.

## Latest evidence

- PR #1773 recorded the prior burst and stale-publication evidence.
- The linked-child regression failed on the unchanged code with publication revision -1 and passed with revision 1 after the fix. The deletion regression observed the removed row at revision 0 in both views before either received revision 1. The corrected code passed both regressions.
- The Windows Robot master-project tests passed for Save As MPO/reload and for a read-only child in the master Gantt. The Save As fixture now installs its test chooser after window initialization, which previously replaced it with the native chooser.
