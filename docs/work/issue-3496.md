# Issue #3496 — View tab KeyTips

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/3496
Contract frozen at: 2026-12-27
Baseline HEAD: `db4483da4`
Baseline working tree: clean

## Goal and scope

Assign unique, operable KeyTips to existing View-tab commands. Do not add commands or change split-button and popup behavior.

## Acceptance

| Required evidence | State | Evidence |
|---|---|---|
| Existing placements have unique, non-prefix keys | Pass | `RibbonKeyTipCoverageTest.tabCommandsHaveKeyTipsNoDuplicates` for the View tab and `viewKeyTipsFollowTheDocumentedSequences` |
| Representative action, focus, compact-width and disabled-state evidence | Partial | Japanese 100% Robot test switches Resource Sheet and Gantt and toggles Timeline at 840 px; headless test covers a disabled View command. Popup route and remaining locale/scale combinations remain. |
| Documented and product-specific keys distinguished | Partial | CSV records Microsoft source for four matching actions. Team Planner is a gallery; its `PP` opens the gallery, not the complete documented native view-selection sequence. |
| Required checks and independent review | Open | Await PR checks and review. |

## Current slice

**Next slice:** Verify popup behavior and the missing locale and scale combinations without overlapping desktop windows.
**Done when:** Record observable action results, focus, disabled state, and popup behavior for the remaining cases.
**Then:** Reconcile the Team Planner gallery route with the documented sequence without changing the split/popup contract; keep native equivalence unclaimed until verified.

## Remaining blockers

- Japanese 125% Robot input was refused before dispatch because another foreground window overlapped the test. No product outcome was observed; the failure screenshot and diagnostic were retained in the GUI test artifacts.
- English 100/125/150% and Japanese 150% have not been run.

## Latest evidence

- `:microproject_ui:test --tests "*RibbonKeyTipCoverageTest" --tests "*RibbonKeyTipTest" --tests "*RibbonCustomizationRenderTest"` passed.
- Japanese 100%: `RibbonKeyTipGuiAcceptanceTest.viewKeyTipsSwitchViewsAndToggleTimelineAtCompactWidth` passed using the class-only Gradle init filter.
- Japanese 125%: the same test failed before input with `GUI_ENVIRONMENT_CONTENDED`.
