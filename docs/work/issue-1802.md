# Issue #1802 — Monochrome linked task expanders

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1802
Contract frozen at: 2026-12-03
Baseline HEAD: `59ac1f37479d9587c6e23a279c9798d4cdf50f07`

## Goal and scope

Give linked subproject outline controls the same 9×9 theme-aware glyphs as regular summary rows. The collapsed glyph also represents a linked child that has yet to load. The Project desktop documentation establishes placement and the plus-sign operation.

## Acceptance

| ID | Required result/evidence | State |
|---|---|---|
| A1 | Collapsed and unloaded children use plus. Expanded children use minus. | Pass |
| A2 | Light and dark theme contrast and 9×9 dimensions | Pass |
| A3 | Windows click collapses and re-expands a linked child, restoring its rows | Pass |
| A4 | Candidate build and GUI acceptance | Pending |

## Current slice

**Implemented:** Use existing task outline glyphs for linked rows in both selection paths. The previous raster assets and configuration keys have no remaining runtime consumers and were removed.

## Latest evidence

- Baseline renderer regression failed with the old glyph. It passed after switching to the standard icons.
- The focused renderer and icon suite passed 424 tests. The full UI suite passed.
- Windows Robot clicked the real linked-project glyph to hide and restore the child row. The MPO read-only checks and the save/reopen scenario also passed.
- Candidate GitHub build and GUI acceptance remain pending.
