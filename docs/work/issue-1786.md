# Issue #1786 — Gantt keypad zoom focus on hosted Windows

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1786
Contract frozen at: 2026-12-03 issue body and comments (none)
Baseline HEAD: `94c4ad051497d91ed0b42229ddaac06599c20aa3`
Baseline working tree: clean isolated worktree

## Goal and scope

Correct only `robotCtrlNumpadDivideAndMultiplyZoomActiveGanttFromGanttAndSpreadsheetFocus` so the real Robot click targets the visible Gantt viewport and verifies keyboard focus before sending keys.

Out of scope: zoom shortcut bindings and dependency interaction (#1784).
Blockers: exact-candidate hosted run required for physical input completion.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Hosted Windows failure captured; fixed candidate uses visible viewport + focus evidence and physical numpad tests pass | open | Baseline #1786 run 47062219313 and method run 47063329074: fails at Gantt focus-owner assertion (line 408), 1 test/1 failure; diagnostic artifact report available locally |
| A2 | Preserve resolution, prior assertions, skip rules | open | source review + exact candidate hosted run pending |
| A3 | Named local verification commands pass | open | pending |
| A4 | PR build and GUI acceptance pass | open | pending |

## Current slice

**Next slice:** Replace the method's click point derived from the full Gantt component size with an intersection of the visible Gantt viewport and on-screen bounds; capture diagnostic geometry and verify Gantt focus owner before physical shortcuts.
**Done when:** the focused method reaches all existing physical key, dispatch-count, viewport, and date assertions; hosted Windows 1024x768 confirms it on candidate SHA.
**Then:** run named local compilation and UI tests, commit, and provide SHA for hosted candidate.

## Remaining blockers

- A1: exact candidate physical GUI run.
- A4: CI required checks.

## Latest evidence

- Tests/build: Baseline hosted target `robotCtrlNumpadDivideAndMultiplyZoomActiveGanttFromGanttAndSpreadsheetFocus` fails at focus acquisition; 1 test, 1 failure, 0 skipped; bounds 1024x768; screenshot shows desktop without app; logs show no test-level skip.
- Physical GUI/manual: hosted baseline runs 47062219313 (class) and 47063329074 (target); fix run pending.
- CI: exact candidate SHA pending.
