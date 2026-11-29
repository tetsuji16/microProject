# Issue #1283 ・ Text Styles 2/2

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1283
Contract frozen at: 2026-11-29 issue body (comments: 0)
Baseline HEAD: `e33009f30`
Baseline working tree: `pr-body.md` was an untracked leftover from issue #1375; replaced with this issue's PR body before edits.

## Goal and scope

Connect the `#1282` `SheetTextStyles` model to sheet rendering, a "Text Styles" dialog, and the ribbon on Task Sheet / Task Usage / Resource Sheet / Resource Usage / Gantt while keeping per-task formats and the bar-label chooser working.

Out of scope: model and MPO persistence (#1282), row height and wrap text (#1286/#1287), Network Diagram and Calendar styles.

Blockers: none (#1282 merged).

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Four sheet tabs + Gantt Format tab expose Text Styles and open the same dialog | pass locally | `MspRibbonOrderDiffTest` + `RibbonButtonBehaviorTest` focused run BUILD SUCCESSFUL; ribbon band now shared |
| A2 | Critical tasks bold -> only critical task rows bold (test) | pass | `SheetTextStyleRendererTest.onlyCriticalTaskRowsUseTheCriticalCategoryFont` |
| A3 | Per-task formatted cells are not overwritten by category styles (test) | pass | `SheetTextStyleRendererTest.perTaskFormatWinsOverTheCategoryFormat` |
| A4 | OK is one Undo step; Cancel changes nothing (test) | pass | `SheetTextStylesDialogTest.okCommitsOneUndoableChangeAndCancelLeavesTheProjectAlone` |
| A5 | Bar label chooser still available from the dialog | pass | `SheetTextStylesDialogTest.readOnlyProjectCannotAcceptAndBarLabelChooserIsStillReachable` |
| A6 | `MISSING_CONTROLS` loses the four `*/TextStyles` entries; `MspRibbonOrderDiffTest` passes | pass | focused run BUILD SUCCESSFUL |
| A7 | Required checks `build` and `GUI acceptance` pass | open | pending PR |

## Current slice

**Next slice:** add one `@GuiJourney` for Task Sheet Format -> dialog -> critical tasks bold -> rendered cell font, then run the issue's exact verification commands and open the PR.
**Done when:** focused tests and `guiTest --tests "*SheetTextStyles*"` pass; PR body checker prints OK.
**Then:** push, create PR, wait for `build` and `GUI acceptance`, integrate review comments, merge.

## Remaining blockers

- A7: CI checks not run yet.
- Physical desktop evidence: pending if the local desktop is unavailable; GUI acceptance workflow is the fallback.

## Latest evidence

- Tests/build: `:microproject_ui:test` BUILD SUCCESSFUL (1m58s); `:microproject_core:test` BUILD SUCCESSFUL (47s); focused ribbon/dialog/renderer run BUILD SUCCESSFUL (30s).
- Physical GUI/manual: pending.
- CI: first run `build` pass and all `verify` pass; `GUI acceptance` failed because `RibbonTextStyles` was disabled on the Task Sheet Format tab. Fixed the enablement condition in `GraphicManager.syncGanttViewRibbonState` (`sheetActive`); rerun pending.

Keep this packet at about 100 lines; detailed history stays in the issue and PR.
