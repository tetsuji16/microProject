## Summary

- Issue: #1754
- Closes #1754
- What changed and why: Recalculate linked automatic task schedules after a Gantt bar move, keep whole-bar Duration intact, and restore the full project snapshot on Undo/Redo.

## Verification

- [x] `.\gradlew.bat :microproject_ui:guiTest --tests "*GanttBarDateDragGuiAcceptanceTest*" --console=plain` → BUILD SUCCESSFUL; 14 tests, 0 failures, 0 skips.
- [x] `.\gradlew.bat :microproject_core:test :microproject_ui:test --console=plain` → BUILD SUCCESSFUL; 1,652 core tests, 3 skipped; UI tests passed.
- [x] `git diff --check` → no output.

## Completion criteria

- [x] 自動スケジュールされた後続タスクを依存境界の前へドラッグしても、確定後の開始・終了が依存関係とカレンダーを満たし、リンクが残る（`GanttBarDateDragGuiAcceptanceTest`）→ `robotDraggingFsSuccessorAcrossDependencyBoundaryKeepsCalculatedDates` passed; dates remained at/after the FS boundary and the dependency remained attached.
- [x] 同タスクを依存境界より後ろへドラッグすると、期間を保って移動できる → The Robot test moved the bar later and verified unchanged Duration.
- [x] Robot 経路で表示、Undo/Redo、MPO 保存・再読込後の日時とリンクを確認する → The Robot test checked rendered dates, one Undo/Redo, and MPO reload of dates and dependency.
- [x] 文書から導いた互換判断と Microsoft の出典が回帰テストに記録されている → Test rationale cites Microsoft's Project scheduling support page and labels the rule document-derived.
- [x] `.\gradlew.bat :microproject_core:test :microproject_ui:test --console=plain` が成功する → BUILD SUCCESSFUL; 1,652 core tests, 3 skipped; UI tests passed.
- [x] `.\gradlew.bat :microproject_ui:guiTest --tests "*GanttBarDateDragGuiAcceptanceTest*" --console=plain` が成功する → BUILD SUCCESSFUL; 14 GUI tests, 0 failures, 0 skips.
- [ ] `build` と `GUI acceptance` が通る

## Command contract

- Command ID and user routes: Gantt task bar drag (`GanttInteractor` interval drag).
- Selection / active-view / lock preconditions: One editable automatically scheduled task is selected in the active Gantt view; task and project are not read-only.
- Model state before → after: Keep dependency links; resolve violating requested dates using dependency and calendar rules while preserving task duration.
- Visible state before → after: The dragged bar and linked task bars display the resolved model dates.
- Undo/Redo and save/reload requirement: One undo and redo restore exact dates and links; MPO save/reload preserves them.
- Invalid-state feedback: Read-only or invalid drag remains rejected without changing model state.

## Implementation

- [x] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [x] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [x] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [x] Focused unit/contract test: `TaskLinkAndBarScheduleTransitionsTest` passed; Core/UI suites passed.
- [x] Real Robot route test: `GanttBarDateDragGuiAcceptanceTest` passed, 14 tests.
- [x] Undo/Redo verified: The new Robot regression and existing schedule tests verify one-step restoration.
- [x] Save/reload verified: The Robot regression saves and reloads MPO and checks dates and dependency.
- [x] Japanese/English and 100/125/150% visual check: not applicable; no layout or rendering style changed.
- [x] `git diff --check` and diff/status review completed.

## Risk / remaining work

- Microsoft compatibility behavior is derived from linked Microsoft support documentation; no Microsoft Project desktop measurement was performed.
- Required `build` and `GUI acceptance` checks remain for CI.
