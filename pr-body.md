## Summary

- Issue: #2089, #2091
- What changed and why: Implemented Task Usage and Resource Usage improvements:
  1. Added task name column (Field.assignmentTaskName) as the second column in Task Usage left spreadsheet
  2. Added resource name column (Field.assignmentResourceName) as the second column in Resource Usage left spreadsheet
  3. Added a Total column at the end of the time-phased area showing aggregated values
  4. Total column displays blank instead of 0 for zero values (Work, Duration, Money)

Closes #2089, #2091

## Verification

- [x] `.\gradlew.bat compileJava --console=plain` → BUILD SUCCESSFUL
- [x] `.\gradlew.bat test --console=plain` → BUILD SUCCESSFUL (5m 17s)
- [x] `.\gradlew.bat :microproject_ui:test --tests "com.microproject.ui.view.views.UsageDetailViewTest" --console=plain` → BUILD SUCCESSFUL
- [x] `git diff --check` is empty.

## Completion criteria

- [x] Task Usage: Leftmost column includes the task name → Added Field.assignmentTaskName to Spreadsheet.Assignment.taskUsage in view.xml
- [x] Resource Usage: Leftmost column includes the resource name → Added Field.assignmentResourceName to Spreadsheet.Assignment.resourceUsage in view.xml
- [x] Calendar view totals: Add columns showing total task hours and total hours according to the active timescale → Added total column in TimeSpreadSheetColumnModel.updateColumns()
- [x] Display a blank cell instead of 0 when the value is zero → Added TotalColumnRenderer in TimeSpreadSheet that shows blank for zero Work, Duration, and Money values
- [ ] PR の `build` と `GUI acceptance` が通る

## Command contract (required for GUI-observable changes)

- Command ID and user routes: RibbonTaskUsageDetail, RibbonResourceUsageDetail
- Selection / active-view / lock preconditions: Standard view activation
- Model state before → after: TimeSpreadSheetModel now has totalColumnIndex tracking
- Visible state before → after: Task/Resource Usage views now show assignment name column and total column with blank-for-zero behavior
- Undo/Redo and save/reload requirement: Not affected (view-only changes)
- Invalid-state feedback: Not applicable

## Implementation

- [x] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [x] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [x] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [x] Focused unit/contract test: `.\gradlew.bat :microproject_ui:test --tests "com.microproject.ui.view.views.UsageDetailViewTest" --console=plain` → BUILD SUCCESSFUL
- [x] Real Robot route test: Not applicable (view rendering changes)
- [x] Undo/Redo verified, or not applicable with reason: Not applicable (view-only configuration changes)
- [x] Save/reload verified, or not applicable with reason: Not applicable (view-only configuration changes)
- [x] Japanese/English and 100/125/150% visual check, or not applicable with reason: Not applicable (localization handled by Messages bundle)
- [x] `git diff --check` and diff/status review completed.

## Risk / remaining work

- None identified