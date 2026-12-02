# Issue #1750 — serialize critical-path task-order access

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1750
Contract frozen at: 2026-12-02, issue body revision created from CI evidence
Baseline HEAD: `343a22df541b82acd7275a7b26281c1dd73f4a73`
Baseline working tree: clean before this issue test

## Goal and scope

Serialize critical-path calculation and task-order mutations to prevent `ConcurrentModificationException` while late dates are read during task-table edits.

Out of scope: critical-path algorithm changes, UI styling, persistence formats, task-order or schedule semantics.
Blockers: none. PR #1747 GUI acceptance exposed the issue; its failed run was reproduced by rerunning the same job.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Concurrent late-date read and task-order reset do not throw | pass | `CriticalPathConcurrentTaskOrderTest` passes on the fixed code |
| A2 | Early/late dates and slack match the serial result | pass | Regression test compares late start, late finish, and total slack |
| A3 | Core, UI, GUI input route, inventory, and diff checks pass | pass | Core 1,645 tests; UI 2,089 tests; GUI input route passed; inventory and diff clean |
| A4 | MPO/MPP/POD formats and scheduling semantics remain unchanged | pass | Production diff only adds `CriticalPath` monitor synchronization; schedule-result assertions pass |
| A5 | Required hosted checks pass | open | PR not opened |

## Current slice

**Next slice:** Stage and review the current diff, then run the PR checklist.
**Done when:** Each issue criterion has evidence in `C:/tmp/mp-1750-pr-body.md` and the checklist prints `OK`.
**Then:** Commit, push, open PR, and wait for required checks on the exact head.

## Remaining blockers

- A5 hosted checks remain.

## Latest evidence

- Tests/build: final focused regression test passed on candidate based on `4b52f0ad8`; full core suite passed (1,645 tests, 0 failures, 2 skipped); full UI suite passed (2,089 tests, 0 failures, 4 skipped).
- Physical GUI/manual: `U26SpreadsheetInputTransactionGuiAcceptanceTest.robotTypesDurationAndPercentAsOneInputTransaction` passed in Japanese; zero uncaught exceptions. `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` exited 0; `git diff --check` clean.
- CI: #1747 repeated GUI acceptance failure identifies the same `ConcurrentModificationException` in `CriticalPath.doPass`; #1746 and #1744 also failed GUI acceptance on the previous head. Candidate PR checks pending.
