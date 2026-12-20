# Issue #2704 — recent project multiple removal

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2704
Contract frozen at: 2026-12-17, issue body
Baseline HEAD: `e697aff9bdebd14c1651753157640ec48101b1a2`
Baseline working tree: change and initial failing regression developed in this session before issue creation.

## Goal and scope

Remove all selected recent-project history entries without deleting files or altering the history format, opening, or pinning.

Out of scope: deleting project files, changing history format, multi-open or multi-pin, MSP compatibility.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | All selected history removed; unselected entry remains after reload | implemented | Original GUI integration test failed before fix and passed after fix; physical route pending |
| A2 | Files retained; no change to format, opening, pinning | implemented | integration assertion and scoped diff |
| A3 | Physical test, UI suite and inventory check pass | pass | Local physical GUI test passed after contention cleared; UI suite passed with 768 MB worker heap; inventory check exit 0 |
| A4 | PR build and GUI acceptance pass | pass | PR #2705 checks passed for e38006670; this record update changes no code or tests |

## Current slice

**Next slice:** Review the PR after this evidence-only update.
**Done when:** PR checklist and required checks pass for the updated candidate.
**Then:** Review CI and unresolved comments.

## Remaining blockers

- None.

## Latest evidence

- Baseline `:microproject_ui:guiTest --tests ...removesMultipleSelectedRecentProjects`: before fix expected 1 remaining, observed 2.
- Same integration test with direct button activation passed after fix. The test was subsequently extended to physical selection and button input.
- Physical route: first run GUI_ENVIRONMENT_CONTENDED; retry passed after the overlapping process exited. Targeted Windows workflow 50071647563 passed.
- Local UI suite: default 512 MB worker failed with OutOfMemoryError; retry using the existing CI 768 MB setting passed (BUILD SUCCESSFUL).
