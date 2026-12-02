## Summary

- Issue: #1755
- Closes #1755
- What changed and why: Recalculate dependency-linked automatic schedules after Duration edits for real assignments, while preserving the existing unassigned-task behavior.
- Testing guidance: Clarify that scheduling regression fixtures must cover distinct automatic/manual and assigned/unassigned code paths, with serial runs and confirmed physical gesture targets.

## Verification

- [x] `.\gradlew.bat :microproject_core:test --tests "*TaskSheetScheduleWorkflowTest*" --console=plain` → BUILD SUCCESSFUL in 3s.
- [x] `.\gradlew.bat :microproject_core:test :microproject_ui:test --console=plain` → BUILD SUCCESSFUL in 51s.
- [x] `.\gradlew.bat :microproject_ui:guiTest --tests "*TaskDurationGuiAcceptanceTest*" --console=plain` → BUILD SUCCESSFUL in 2m 37s; both GUI tests passed.
- [x] `git diff --check` → no output.

## Completion criteria

- [x] 自動スケジュールされた未割当タスクの Duration を変更すると、開始を保ったまま新しい期間とカレンダーに合う Finish が設定される（`TaskSheetScheduleWorkflowTest`）→ `durationEditRecalculatesSuccessorAsOneUndoableTransaction` and the existing manual-calendar cases passed.
- [x] 自動スケジュールされた実割当タスクでも、Duration、Finish、後続タスクの日付が再計算される（`TaskSheetScheduleWorkflowTest`）→ `durationEditWithRealAssignmentRecalculatesFinishAndSuccessorAsOneUndoableTransaction` passed.
- [x] 1回の Undo で期間・日付・依存先が編集前へ戻り、Redo で編集後へ戻る → Core regression asserts one Undo/Redo restores Duration, Start, Finish, and successor dates.
- [x] Robot で Duration セル編集後にタスク表の Finish 表示が更新される（`TaskDurationGuiAcceptanceTest`）→ `f2DurationEditCommitsThroughTheVisibleSpreadsheetWithoutUnexpectedDialog` passed; Finish cell changed after physical edit.
- [x] 文書から導いた互換判断と Microsoft の出典が回帰テストに記録されている → Core regression comment cites Microsoft's Duration support page and labels the rule document-derived.
- [x] `.\gradlew.bat :microproject_core:test :microproject_ui:test --console=plain` が成功する → BUILD SUCCESSFUL in 51s.
- [x] `.\gradlew.bat :microproject_ui:guiTest --tests "*TaskDurationGuiAcceptanceTest*" --console=plain` が成功する → BUILD SUCCESSFUL in 2m 37s; both GUI tests passed.
- [ ] `build` と `GUI acceptance` が通る

## Command contract

- Command ID and user routes: Task table Duration cell edit (`Field.duration` → `TaskSheetScheduleWorkflow.applyDuration`).
- Selection / active-view / lock preconditions: One editable automatically scheduled task is selected in the task table; project is not read-only.
- Model state before → after: Keep Start; update Duration and Finish from the task work calendar; recalculate automatically scheduled successors.
- Visible state before → after: Duration and Finish cells display the committed model values after edit.
- Undo/Redo and save/reload requirement: One undo/redo restores the full project schedule; MPO round-trip retains the dates.
- Invalid-state feedback: Read-only or invalid edits remain rejected without changing project state.

## Implementation

- [x] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [x] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [x] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [x] Focused unit/contract test: `TaskSheetScheduleWorkflowTest` passed; unassigned and real-assignment cases covered.
- [x] Real Robot route test: `TaskDurationGuiAcceptanceTest` passed; two tests.
- [x] Undo/Redo verified: Core regression checks one-step restoration of model values and linked successor dates.
- [x] Save/reload verified: Robot regression saves/reopens MPO and checks Finish, successor Start, and dependency.
- [x] Japanese/English and 100/125/150% visual check: not applicable; no layout or rendering style changed.
- [x] `git diff --check` and diff/status review completed.

## Risk / remaining work

- Microsoft compatibility behavior is derived from the linked Microsoft support documentation; no Microsoft Project desktop measurement was performed.
- Required `build` and `GUI acceptance` checks remain for CI.
