## Summary

- Issue: Refs #1736
- What changed and why: Make fresh/default task-table headers readable on one line while retaining saved user width and wrap choices.

## Verification

- [x] `.\gradlew.bat :microproject_ui:test --tests "*SpreadSheetColumnHeaderWrapTest" --tests "*WorkspaceV2Test" --console=plain` → passed (included `SpreadsheetViewSupportTest` regression too; 3 suites)
- [x] `.\gradlew.bat :microproject_ui:test --console=plain` → BUILD SUCCESSFUL
- [ ] `.\gradlew.bat :microproject_ui:guiTest --tests "*TaskTableGanttGridGuiAcceptanceTest.productionTaskColumnsReportReadableLayoutAtCommonWindowSizes" --tests "*TaskTableGanttGridGuiAcceptanceTest.physicalHeaderWrapGrowsTheHeaderRowKeepsGanttAlignedAndCanBeSwitchedOffFromThePopup" -PguiTestSuite=full -PguiTestLocale=ja --max-workers=1 --console=plain` → parent-owned Robot run pending
- [ ] `.\gradlew.bat :microproject_ui:guiTest --tests "*TaskTableGanttGridGuiAcceptanceTest.productionTaskColumnsReportReadableLayoutAtCommonWindowSizes" --tests "*TaskTableGanttGridGuiAcceptanceTest.physicalHeaderWrapGrowsTheHeaderRowKeepsGanttAlignedAndCanBeSwitchedOffFromThePopup" -PguiTestSuite=full -PguiTestLocale=en --max-workers=1 --console=plain` → parent-owned Robot run pending
- [x] `:microproject_ui:compileGuiTestJava` → BUILD SUCCESSFUL (47 existing warnings)
- [x] `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` → exit 0
- [x] `git diff --check` is empty.

## Completion criteria

- [ ] 新規のガント・タスク シートと既定列を使う文書で、既定の見出しが一行で表示され、その文字列が初期列幅に収まる → production GUI assertion added; physical locale checks pending
- [ ] 日本語と英語の GUI で、見出しの手動折り返しと幅調整が機能し、保存した列レイアウトを MPO 再読込で復元できる → parent-owned Robot/MPO run pending
- [x] 修正前に新規の一行表示の回帰テストが失敗し、修正後に通る → red on baseline (`SpreadsheetViewSupportTest.java:55`), green after fix in focused test run
- [x] UI テスト、テストインベントリ、差分の検証が通る → `:microproject_ui:test` BUILD SUCCESSFUL; inventory exit 0; diff check empty
- [ ] PR の `build` と `GUI acceptance` が通る

## Risk / remaining work

- Keep `Refs #1736` until the parent-owned Japanese/English physical GUI and MPO save/reload routes pass; then update the PR body and close the issue.
