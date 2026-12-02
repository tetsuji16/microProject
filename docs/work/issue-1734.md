# Issue #1734 — Team Planner consistency

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1734
Contract: https://github.com/tetsuji16/microProject/issues/1734#issuecomment-7312996890
Baseline HEAD: ce2b373fac1cefa9379c4d5da741ab6edfccd6ee
Baseline working tree: clean

## Acceptance

| Result | State | Evidence |
| --- | --- | --- |
| Gantt date labels and aligned timeline | implemented | TeamPlannerCanvasTest.weeklyTickUsesTheGanttDayOfMonthLabel |
| Right side collapses without lists | implemented | TimelineTeamPlannerRibbonGuiAcceptanceTest.timelineAndTeamPlannerFormatTabsActOnTheirViews |
| Shared timescale tier labels and independent zoom | implemented | TimelineTeamPlannerRibbonGuiAcceptanceTest.teamPlannerTimescaleCommandsChangeItsOwnScaleOnly |
| Close returns to the same document's Gantt | implemented | Physical Close failed on 97b2fdead, before the fix |
| Draggable divider and synchronized vertical position | implemented | TeamPlannerDialogGuiAcceptanceTest.resourceColumnWidthStaysWithinItsContract |
| One-pixel horizontal header lines | implemented | TeamPlannerCanvasTest.theTwoDateTiersShareOneThinGanttGridLine |

## Current slice

Next slice: verify the final version on Windows in English and Japanese and
record the Gradle and required CI results in the PR.
Done when: the affected tests, checklist, build and GUI acceptance pass.
Then: merge the reviewed PR.

## Evidence

The locale-specific GUI suites and final full UI test are in progress. The
focused Team Planner, timescale, input architecture and spreadsheet grid test
selection passes. The PR records the final evidence for all acceptance rows.
