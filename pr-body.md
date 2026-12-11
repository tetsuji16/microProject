## Summary

Refs #2124

- Issue: Team Plannerの縦方向ドラッグにおける割り当て置換の実績保持
- What changed and why: 自動回避を伴う移管で、実績済み作業の終了より前に残作業を配置しないようにする。

## Verification

- [x] `.\gradlew.bat :microproject_core:test --tests "*TeamPlannerServiceTest" --tests "*AssignmentServiceTest" --console=plain` → BUILD SUCCESSFUL; 59 TeamPlannerServiceTest and 36 AssignmentServiceTest cases, 0 failures (`--rerun-tasks`).
- [x] `git diff --check` is empty. → empty.

## Completion criteria

- [x] 複数担当者付きのタスクで、実績あり／なしを担当者置換とTeam Planner縦移動で比較し、実績・残作業の移管・Undo一回の結果が一致する。 → `TeamPlannerServiceTest.verticalDropAndDirectReassignPreserveTheOrdinaryReplacementWindow` and `automaticOverallocationAvoidanceOnFreeRowMatchesOrdinaryReplacement` (actuals on/off); final focused core command passed, 59 TeamPlannerServiceTest + 36 AssignmentServiceTest, 0 failures.
- [ ] `build` と `GUI acceptance` が通る。

## Command contract (required for GUI-observable changes)

- Command ID and user routes: Team Planner assignment bar vertical drag to another resource row.
- Selection / active-view / lock preconditions: selected assignment is assignable, destination is a different resource in the task project resource pool; collaboration lock is acquired as needed.
- Model state before → after: source assignment retains actual work/history; destination receives remaining work only; existing co-assignment unchanged; schedule shifts only as required by automatic overallocation avoidance.
- Visible state before → after: assignment bar moves to destination row; rejected moves retain their original state.
- Undo/Redo and save/reload requirement: one Undo restores original source/destination/schedule; Redo restores the transfer. Existing GUI acceptance covers MPO reopen.
- Invalid-state feedback: current Team Planner rejection feedback.

## Implementation

- [x] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [x] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [x] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [x] Focused unit/contract test: `:microproject_core:test --tests "*TeamPlannerServiceTest" --tests "*AssignmentServiceTest" --rerun-tasks --console=plain` → BUILD SUCCESSFUL; 95 tests, 0 failures.
- [x] Real Robot route test: `TeamPlannerDialogGuiAcceptanceTest.robotVerticalHandoverKeepsRecordedWorkAndPersistsOneUndoableTransfer` passed in `%TEMP%\2124-gui.log` (2026-12-11 23:15 JST). A later run at 23:24 JST was blocked before Robot dispatch by a foreground Claude window overlapping the test area; see Risk.
- [x] Undo/Redo verified, or not applicable with reason: focused core tests assert one-step Undo and Redo for actual/no-actual transfer.
- [x] Save/reload verified, or not applicable with reason: `TeamPlannerDialogGuiAcceptanceTest.robotVerticalHandoverKeepsRecordedWorkAndPersistsOneUndoableTransfer` exercises MPO persistence and passed in the logged full GUI run.
- [x] Japanese/English and 100/125/150% visual check, or not applicable with reason: no layout or rendered UI change; the patch changes assignment mutation semantics only.
- [x] `git diff --check` and diff/status review completed. → `git diff --check` empty; only the three scoped core files, issue packet, and PR body changed.

## Risk / remaining work

- `GUI acceptance` was attempted locally with `.\gradlew.bat :microproject_ui:guiTest --console=plain`; the full run had 8 failures and stalled in `NewProjectCalendarDefaultsGuiAcceptanceTest.physicalFileNewAndNoDialogUseTheSessionSnapshotInsteadOfTheActiveDocument`, then was interrupted. This required issue criterion remains unmet pending exact-head CI.
- The Team Planner Robot route passed once in the full run. A subsequent physical attempt was blocked before dispatch at 2026-12-11 23:24 JST: foreground PID 21660 (`claude`, `Chrome_WidgetWin_1`, title `Claude`, bounds `1273,0,1294,1399`) overlapped test bounds `720,380,1120,680`. This is desktop contention evidence, not a product assertion failure; no retry was run.
- PR #2296 reports the automatic overallocation avoidance path can start transferred remaining work before the source actual-work finish; the focused core comparisons cover actuals on/off and row-only auto-avoid behavior.
