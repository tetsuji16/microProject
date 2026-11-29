# Issue #1572 — Nonworking header regression

State: local verification complete; PR checks pending.
Issue: https://github.com/tetsuji16/microProject/issues/1572
Baseline: `5612dfd93` on `origin/master`; initial worktree clean.

## Scope

Add the preserved #1565 follow-up test for a nonworking MSPDI header start, recalculation, and MPO round trip. Production behavior and imported task-date fidelity are outside this issue.

## Acceptance

- A1: `MpoProjectDatesRoundTripTest.nonWorkingHeaderStartSurvivesRecalculationAndMpoRoundTrip` passed on current master.
- A2: focused exchange test and full exchange suite passed (434 tests, 0 failures/errors/skips); inventory check and diff check passed.
- A3: PR build and GUI acceptance pass; pending.

## Current slice

Apply the preserved test and verify it on current master. Next: open the PR and verify its required checks.
