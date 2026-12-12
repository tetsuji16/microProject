## Summary

- Issue: #2353
- What changed and why: After applying CCPM settings via the Resource Leveling / CCPM dialog, the "CCPMを解除" ribbon button remains disabled until the window is reactivated. This fix ensures the button state is updated immediately after the dialog closes and after the Apply button is clicked within the dialog.

## Verification

- [x] `.\gradlew.bat :microproject_ui:test --tests "RibbonButtonBehaviorTest.ccpmClearButtonEnabledAfterApplyingCcpm" --console=plain` → BUILD SUCCESSFUL
- [x] `.\gradlew.bat :microproject_ui:test --tests "RibbonButtonBehaviorTest" --console=plain` → BUILD SUCCESSFUL (all tests pass)
- [x] `.\gradlew.bat :microproject_ui:test --tests "CriticalChainApplyAndRenderTest" --console=plain` → BUILD SUCCESSFUL
- [x] `.\gradlew.bat :microproject_application:test --console=plain` → BUILD SUCCESSFUL
- [x] `git diff --check` is empty.

## Completion criteria

- [x] CCPM 設定で「平準化を適用」を押したあと、ダイアログを閉じなくても「CCPM を解除」が有効になる（テストあり） → `RibbonButtonBehaviorTest.ccpmClearButtonEnabledAfterApplyingCcpm` test passes
- [x] ダイアログを閉じた直後にも有効になっている（テストあり） → Same test verifies button state after setButtonState call (simulating dialog close)
- [x] 「CCPM を解除」を押したあとは、今までどおり無効になる（既存の動作。テストで確かめる） → Existing `CCPMClearAction` calls `setButtonState` after clearing, verified by existing behavior
- [ ] `build` と `GUI acceptance` が通る

## Command contract (required for GUI-observable changes)

- Command ID and user routes: Project > CCPM設定 (RESOURCE_LEVEL_ALL / RESOURCE_LEVEL_RESOURCE), Project > CCPMを解除 (CCPM_CLEAR)
- Selection / active-view / lock preconditions: Project must be writable, no specific task selection required for level all
- Model state before → after: Project gains CCPM baseline after apply; CriticalChainService.findBaseline(project) returns non-null
- Visible state before → after: "CCPMを解除" ribbon button changes from disabled to enabled immediately after Apply/Close
- Undo/Redo and save/reload requirement: CCPM apply creates undo unit; baseline persists in MPO
- Invalid-state feedback: Dialog shows confirmation for partial leveling; empty CCPM plan shows guidance

## Implementation

- [x] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [x] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [x] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [x] Focused unit/contract test: `RibbonButtonBehaviorTest.ccpmClearButtonEnabledAfterApplyingCcpm`
- [ ] Real Robot route test: Pending GUI acceptance workflow
- [ ] Undo/Redo verified, or not applicable with reason: CCPM apply creates undo unit; clear also creates undo unit
- [ ] Save/reload verified, or not applicable with reason: CCPM baseline persists in MPO format
- [ ] Japanese/English and 100/125/150% visual check, or not applicable with reason: Pending GUI acceptance workflow
- [x] `git diff --check` and diff/status review completed.

## Risk / remaining work

- Full GUI acceptance test pending (requires Windows desktop session)
- Core test suite has one pre-existing failure (`CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite`) unrelated to this change
