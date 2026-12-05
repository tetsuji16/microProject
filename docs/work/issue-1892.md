# Issue #1892 — lazy singleton thread safety inventory

State: OPEN (inventory complete, decision reserved to the owner)
Issue: https://github.com/tetsuji16/microProject/issues/1892
Contract frozen at: 2026-12-05 (issue body)
Baseline HEAD: `6e10eaf4e`
Baseline working tree: clean apart from pre-existing `worktrees/*` submodule notices

## Goal and scope

Inventory every lazy static singleton named in the issue: initialisation
shape, whether it is safe, and whether a worker path reaches it. File child
issues only for the classes that need a fix.

Out of scope: code changes in this issue; the #1876 global-context redesign.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Per-class inventory recorded | pass | issue comment table |
| A2 | Worker-path contract violations listed (or none) | pass | issue comment |
| A3 | Child issues for classes that need a fix | pass | child issue filed, see comment |

## Measurement

Probe: 16 threads released by a `CyclicBarrier`, 400 rounds, field reset
through reflection between rounds (`SingletonRaceProbeTest`, thrown away, not
committed). A "duplicate round" is a round where the getters returned more than
one object identity.

| Getter | Duplicate rounds | Distinct objects (max) |
|---|---|---|
| `EditOption.getInstance` | 393/400 | 16 |
| `Project.getDummy` | 391/400 | 16 |
| `CalendarOption.getInstance` | 106/400 | 6 |
| `TimesheetOption.getInstance` | 77/400 | 6 |
| `EnterpriseResource.getUnassignedInstance` | 49/400 | 3 |
| `NormalTask.getUnassignedInstance` | 34/400 | 10 |
| `FieldConverter.getInstance` | 7/400 | 3 |
| `ScheduleOption.getInstance` | 5/400 | 16 |
| `ResourceImpl.getUnassignedInstance` | 5/400 | 16 |
| `AdvancedOption` / `GanttOption` / `CalculationOption` / `DependencyType.Format` | 1-2/400 | 2 |
| `PercentFormat.getInstance` | 0/400 | 1 |

Already safe: `Configuration`, `Dictionary`, `SessionFactory` (`synchronized`),
`GeneralOption` (eager `static final`), and the #1041 classes
(`CalendarService`, `CalendarCatalog`, `WorkDay`, `WorkingHours`,
`DurationFormat`, `RateFormat`, `DateTime.getZeroDate/getMaxDate`) which are
covered by `LazySingletonThreadSafetyTest`.

Worker path: the import job runs on a worker and `Task.setStart` (L454) calls
`CalendarOption.getInstance()`, so an import that races the EDT can build two
`CalendarOption` objects and use two different option values for one import.
The same frame reads `Environment.isImporting()`, the static flag of #1890.

## Decision

Fix `CalendarOption` (the measured, worker-reachable one) and `EditOption`
(the highest duplicate rate and a formatting singleton read from rendering and
parsing on both threads) first. The `Project.dummy` / `UNASSIGNED` getters are
measured but identity-sensitive only inside a single call, so they are lower
risk; list them in the child issue as a second slice. `PercentFormat`,
`Configuration`, `Dictionary`, `SessionFactory`, `GeneralOption` need no change.

## Current slice

**Next slice:** owner approves the child issue; implementation follows there.
**Done when:** decision recorded.
**Then:** close this inventory issue.
