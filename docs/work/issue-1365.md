# Issue 1365: physical IME, Gantt tooltip, and themed ribbon evidence

Issue #1365 is the verification slice of #1105. The Gantt drag tooltip,
Undo/Redo, and themed ribbon journeys were recorded in the issue comment on
2026-11-26. The remaining gap was a new Japanese task name typed through the
active IME and saved/reloaded, so this change adds that physical acceptance
journey and records it here.

## New physical IME journey

`CanonicalProjectWindowGuiAcceptanceTest.robotTypesANewJapaneseTaskNameAndSurvivesMpoReload`
runs only on Windows when `ImeTextInputSupport.isJapaneseImeActive()` is true:

1. opens an empty task Name cell and starts editing with physical F2;
2. opens the input context and sends `VK_HIRAGANA`, then the `S` and `E` keys;
3. waits for a real IME composition, presses Space to convert and Enter to
   commit the candidate;
4. asserts the committed editor text contains Japanese script, Enter commits
   the cell, and the model and rendered cell hold the same text;
5. saves the project as MPO with `MpoFileImporter`, reloads it, and asserts the
   task with the same unique id still has the committed name.

The test writes `ime-new-input.png` and `ime-new-input.txt` under
`build/reports/guiTest-artifacts/`. On this desktop the IME is in kana input
mode, so `S`+`E` produced とい and Space converted it to 問. The test records the
committed candidate instead of hard-coding a reading, so a romaji-mode IME also
passes.

The test is not a new `@GuiJourney` input mechanism: the existing `CELL_EDIT`
journey already owns physical cell typing, and `docs/test-strategy.md` keeps one
journey per mechanism. This test is the environment-gated physical check for the
IME composition path and runs in the `full` suite; it skips when no Japanese IME
is active.

## Recorded results

| Item | Value |
|---|---|
| Base | `master` at `912d8991f7094f60cb4d0db7531960a512a4187d` |
| Environment | Windows 11, JDK 25.0.4.1, `user.language=ja`, MS-IME active |
| New journey command | `.\gradlew.bat :microproject_ui:guiTest -PguiTestSuite=full --tests "com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest.robotTypesANewJapaneseTaskNameAndSurvivesMpoReload" --console=plain --max-workers=1 --no-daemon` |
| New journey result | BUILD SUCCESSFUL; `tests=1`, `skipped=0`, `failures=0`, `errors=0`; committed text `問` |
| Whole class regression | `.\gradlew.bat :microproject_ui:guiTest -PguiTestSuite=full --tests "com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest" --console=plain --max-workers=1 --no-daemon` → BUILD SUCCESSFUL in 44s; `tests=5`, `skipped=0`, `failures=0`, `errors=0` |
| Existing reconversion journey | `...robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes` → BUILD SUCCESSFUL; `tests=1`, `skipped=0`, `failures=0` |
| Gantt/theme GUI suite | `.\gradlew.bat :microproject_ui:guiTest --tests "*Gantt*" --tests "*Preferences*" --tests "*Find*" --tests "*Scroll*" --tests "*Zoom*" --tests "*Theme*" --console=plain --max-workers=1 --no-daemon` → BUILD SUCCESSFUL in 9m 8s; 23 classes, `tests=79`, `skipped=0`, `failures=0`, `errors=0` |
| Japanese bundle | `.\gradlew.bat :microproject_core:test --tests "com.microproject.i18n.JapaneseClientBundleTest" --console=plain --max-workers=1 --no-daemon` → BUILD SUCCESSFUL |
| Dark CCPM bands | `.\gradlew.bat :microproject_ui:test --tests "com.microproject.ui.view.views.CriticalChainBufferChartPanelThemeTest" --console=plain --max-workers=1 --no-daemon` → BUILD SUCCESSFUL |

The Gantt drag tooltip and themed ribbon journeys are
`GanttBarDateDragGuiAcceptanceTest` and `RibbonIconThemeContrastGuiAcceptanceTest`
/ `DarkThemeGanttGuiAcceptanceTest`; their 18-case result and screenshots are
recorded in
https://github.com/tetsuji16/microProject/issues/1365#issuecomment-7192786844.

## Scope note

The physical IME journey is automated rather than a person watching the screen;
it drives the real Windows IME through Robot and checks the model, the rendered
cell, and the MPO round trip. The pixel-level theme check for the CCPM buffer
bands remains in `CriticalChainBufferChartPanelThemeTest` (#1364), which is the
automated replacement accepted in that issue.

The manual `installDist` / `run_microproject_clean.bat` steps from the issue's
検証 section were not repeated: the Robot journey launches the production
`MainRibbonFrame` and `GraphicManager` path directly, and no project file outside
the temporary test fixtures was saved.
