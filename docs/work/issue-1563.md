# Issue #1563 — Gantt workspace restore

State: Implementation and required local verification complete; ready for parent PR integration.
Issue: https://github.com/tetsuji16/microProject/issues/1563
Base: latest `origin/master` `7b64bdadb` (#1535 included).
Worktree: `C:\tmp\microproject-issue-1563`, branch `issue/1563-gantt-workspace-restore`.

## Acceptance

| ID | Criterion | State | Evidence |
|---|---|---|---|
| A1 | Saved workspace point stable during initial layout; later center-date resize preserved | done | `GanttInitialDisplayTest`; fixed version passes; unchanged source fails (saved 1.7993088E12 → 1.80002304E12, x=744) |
| A2 | MPO save/load/File Open restores left date within one pixel and exact scale | done | Robot GUI route: same origin/end/scale=5, x=3956, left=1799389440000 before and after; fresh session read agrees |
| A3 | Pending user scroll/zoom wins; normal later resize centers | done | `GanttInitialDisplayTest.manualViewportChangeWinsBeforeLayoutCompletionAndLaterResizeCenters`; GUI physical resize center date unchanged |
| A4 | Origin expansion, clamping, and retry preserved | done | `ScaledScrollPaneTest` origin tests and `deferredResizePreservationKeepsClampedOriginRestoreRetry` |
| A5 | Task dates, dependencies, Undo and MPO content unchanged | done | GUI compares task IDs/dates, dependency predecessor/successor IDs, FS kind and 86,400,000 ms lag, and available Undo/Redo name snapshots before/after physical viewport actions in the same project; task/dependency snapshots also match after reopen |
| A6 | Windows physical path and resize verified | done | GUI Robot on 2560×1440: Ctrl-wheel 2→5, scrollbar value 3716→3956, window edge drag 1200→1290; viewport date preserved |
| A7 | Prescribed commands and diff check pass | done | logs under `build/issue-1563-*.txt`; full UI suite 2025 tests / 314 suites, 0 failures/errors |
| A8 | build and GUI acceptance pass | pending | Parent will create PR and wait for required checks |

## Implementation summary

- `ScaledScrollPane` can defer its optional center-date resize behavior during an owning view's startup layout. Completion records the current center and extent without moving the viewport.
- `GanttView` starts the deferral during workspace restoration. Its existing hierarchy-validation hook ends it only after the window is validated and no responsive divider update is pending; a zero-width viewport stays pending and requests validation after resize/show.
- The shared scroll pane default is unchanged for other views. Origin-change left-date restoration and its clamp/retry path remain active.
- Pre-fix GUI reproduction with the new fixture and production changes stashed: saved left date `1.79938944E12`, reopened `1.8093888E12`, saved x `3956` (about 116 days drift). Fixed GUI run restores exact date and x.
- An earlier diagnostic fixture with too short a range produced x 257→43 because saved x exceeded final maxX=43. The test now extends the workspace range before interaction and saves x=3956 within its valid range.

## Verification

- `GantInitialDisplayTest.restoredWorkspaceKeepsLeftEdgeThroughInitialSplitWidthChange` fails on unchanged production source and passes with the fix.
- `ScaledScrollPaneTest` passes, including origin expansion and delayed clamped retry.
- `WorkspaceConflictSaveGuiAcceptanceTest` passes all 3 tests. Physical route log: screen 2560×1440; window 1200×700; scale 2→5; scrollbar value 3716→3956 (maximum 7991, extent 428); after close, fresh `CollaborationSession.loadWorkspace`, and File/Open, origin/end/scale/x/left-edge/view width match; later physical resize 1200→1290 keeps center date `1816646400000`.
- Focused rerun after strengthening model guards: `physicalGanttZoomAndScrollSurviveMpoWorkspaceReload` passes with task/dependency snapshots and `getEditNames`, `getUndoNames`, `getRedoNames`, next undo/redo names, and canUndo/canRedo unchanged across physical zoom/scroll on the same project.
- `:microproject_ui:test`: `BUILD SUCCESSFUL`; 2,025 tests, 0 failures, 0 errors across 314 suites.
- `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json`: exit 0.
- `git diff --check`: empty.

## Remaining work

- Parent creates and pushes the PR, runs the checklist checker, and waits for `build` and `GUI acceptance`.
