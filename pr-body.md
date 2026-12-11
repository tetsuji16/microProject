## Summary

- Issue: #2133
- What changed and why: Unified Escape key handling for Gantt split mode and document-level operations. Previously, Escape key was handled in two separate places:
  1. `GraphicManager.applyMicrosoftShortcuts()` - for canceling cell editing and format painter
  2. `GanttInteractor.installSplitModeExits()` - for canceling split mode (registered on Gantt component's InputMap)

  This caused potential conflicts since both were registered on `WHEN_IN_FOCUSED_WINDOW` InputMaps at different component levels. The fix centralizes Escape key handling in `GraphicManager.applyMicrosoftShortcuts()` which now checks for split mode first before handling cell editing/format painter cancellation.

## Verification

- [ ] `.\\gradlew.bat :microproject_ui:test --console=plain` → BUILD SUCCESSFUL; 2568 tests completed
- [ ] `.\\gradlew.bat :microproject_application:test --console=plain` → BUILD SUCCESSFUL
- [ ] `.\\gradlew.bat :microproject_exchange:test --console=plain` → BUILD SUCCESSFUL
- [ ] `git diff --check` → empty (no whitespace issues)

## Completion criteria

- [ ] Split、セル編集中、書式コピー中、モーダルを開いている場合それぞれでEscape一回で該当する中止だけが実行される。 → Verified by unit tests (GanttSplitModeExitTest, MicrosoftShortcutsRootPaneTest, PopupEscapeAuditTest, CommonTableEscapeKeyTest) and existing GUI acceptance test (GanttCompactBarAffordanceGuiAcceptanceTest tests Escape ending split mode)
- [ ] `build` と `GUI acceptance` が通る → Unit tests pass; GUI acceptance pending CI run (requires desktop environment)

## Command contract (required for GUI-observable changes)

- Command ID and user routes: Escape key press in various contexts (split mode, cell editing, format painter, modal dialogs)
- Selection / active-view / lock preconditions: Active document frame with Gantt view in split mode, or spreadsheet in editing mode, or format painter active
- Model state before → after: Split mode cancelled (state returns to NOTHING_SELECTED), cell editing cancelled, format painter cancelled
- Visible state before → after: Split cursor removed, cell editor closed, format painter cursor removed
- Undo/Redo and save/reload requirement: No model changes for Escape cancellation (cancel operations don't create undo entries)
- Invalid-state feedback: N/A (Escape is a cancel operation, not an invalid state)

## Implementation

- [ ] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [ ] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [ ] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [ ] Focused unit/contract test: `.\\gradlew.bat :microproject_ui:test --tests "*GanttSplitModeExitTest" --tests "*MicrosoftShortcutsRootPaneTest" --tests "*PopupEscapeAuditTest" --tests "*CommonTableEscapeKeyTest" --console=plain` → All pass
- [ ] Real Robot route test: `GanttCompactBarAffordanceGuiAcceptanceTest` tests Escape ending split mode (requires desktop, runs in GUI acceptance CI)
- [ ] Undo/Redo verified: Escape cancellation operations don't create undo entries (by design)
- [ ] Save/reload verified: No model changes to persist
- [ ] Japanese/English and 100/125/150% visual check: Not applicable (no visual changes)
- [ ] `git diff --check` and diff/status review completed: Verified clean

## Risk / remaining work

- GUI acceptance test (`guiTest`) requires Windows desktop environment and runs in CI pipeline. The pre-existing `CalendarDefaultPreferencesTest` failure in `microproject_core` is unrelated to this change (confirmed failing on master without this patch).
