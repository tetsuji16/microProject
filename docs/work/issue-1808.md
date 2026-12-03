# Issue #1808 — Outdent round-trip task identity

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1808
Contract frozen at: 2026-12-03
Baseline HEAD: `1d9f4cad8375dc7ab67d7635b3be06308f039b8d`

## Goal and scope

Assert that the outdented task returns with the UID recorded by the actual MPO export. MSPDI must use a positive stored UID for a task created with a negative local UID.

## Acceptance

| ID | Required result/evidence | State |
|---|---|---|
| A1 | Keyboard outdent plus save/reload matches the UID stored in the package | Pass |
| A2 | Keyboard input, Undo, Redo, outline and trailing row retain their checks | Pass |
| A3 | Existing exchange fixture covers negative source UID remapping | Pass |
| A4 | Candidate build and GUI acceptance | Pending |

## Current slice

**Implemented:** The GUI fixture reads the saved task-identity map with the existing JSON parser and verifies the same task in the reloaded model.

## Latest evidence

- [Windows full release](https://github.com/tetsuji16/microProject/actions/runs/47093024046) observed local UID -999999308 and reloaded UID 3.
- The focused exchange negative-UID test and the Windows physical outdent/save/reload test passed.
