# Issue #2704 — recent project multiple removal

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2704
Contract frozen at: 2026-12-17, issue body
Baseline HEAD: `e697aff9bdebd14c1651753157640ec48101b1a2`
Baseline working tree: change and initial failing regression developed in this session before issue creation.

## Goal and scope

Remove all selected recent-project history entries without deleting files or altering the history format, opening, or pinning.

Out of scope: deleting project files, changing history format, multi-open or multi-pin, MSP compatibility.
Blockers: desktop Robot input blocked by overlapping independent microProject process.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | All selected history removed; unselected entry remains after reload | implemented | Original GUI integration test failed before fix and passed after fix; physical route pending |
| A2 | Files retained; no change to format, opening, pinning | implemented | integration assertion and scoped diff |
| A3 | Physical test, UI suite and inventory check pass | pending | GUI_ENVIRONMENT_CONTENDED; see PR risk |
| A4 | PR build and GUI acceptance pass | pending | PR checks |

## Current slice

**Next slice:** Run physical GUI route on an uncontended desktop and verify required checks.
**Done when:** Robot test passes with two selected entries, one retained entry and persisted history; UI suite and inventory pass.
**Then:** Review CI and unresolved comments.

## Remaining blockers

- Physical test encountered a foreground microProject window overlapping the test window; do not close that application or change desktop settings.

## Latest evidence

- Baseline `:microproject_ui:guiTest --tests ...removesMultipleSelectedRecentProjects`: before fix expected 1 remaining, observed 2.
- Same integration test with direct button activation passed after fix. The test was subsequently extended to physical selection and button input.
- Physical route: GUI_ENVIRONMENT_CONTENDED, unrelated process PID 29632, 2026-12-17 14:01 UTC.