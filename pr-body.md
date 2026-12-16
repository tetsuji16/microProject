## Summary

- Issue: Closes #2091
- Resource Usage time buckets and whole-row Work retain their existing definitions. The time sheet now uses the same field context for interval assignment and value retrieval, including when the context is replaced.
- Added daily and weekly resource and assignment coverage, and checked restored columns and details after zoom in the existing ribbon test.

## Verification

`$root` is the candidate worktree directory.

- [x] `.\gradlew.bat -p $root :microproject_ui:test --tests com.microproject.ui.view.spreadsheet.time.ResourceUsageWorkBucketsTest --console=plain` → 1 test passed. The test checks both resources and assignments across 14 daily and 2 weekly buckets.
- [x] `.\gradlew.bat -p $root :microproject_ui:guiTest --tests com.microproject.ui.frame.UsageNameAndWorkGuiAcceptanceTest -PguiTestLocale=ja --console=plain` → 4 tests passed on Windows.
- [x] `.\gradlew.bat -p $root :microproject_ui:guiTest --tests com.microproject.ui.frame.UsageNameAndWorkGuiAcceptanceTest -PguiTestLocale=en --console=plain` → 4 tests passed on Windows.
- [x] `git diff --cached --check` → no whitespace errors.

## Completion criteria

- [x] 新規のリソース配分状況で左端に資源名が見え、行全体と選択中のタイムスケールの作業量が正しい。対象のゼロは空欄、非ゼロは数値で表示される。 → ResourceUsageWorkBucketsTest and UsageNameAndWorkGuiAcceptanceTest passed.
- [x] 既存の列・詳細項目の明示設定や作業量モデルを変更せず、日英の操作回帰と保存済み設定の復元が通る。 → UsageNameAndWorkGuiAcceptanceTest passed 4/4 in each language, including restored settings after zoom.
- [ ] PR の `build` と `GUI acceptance` が通る

## Command contract

The existing View ribbon opens Resource Usage and the zoom controls change the displayed time intervals. Resource and assignment rows retain their identities and Work values. Column and detail settings remain unchanged on zoom. These view operations do not modify project data or require Undo/Redo. The existing workspace serialization and restore route is covered by the GUI tests.

## Risk / remaining work

The full UI suite reports one font-family comparison failure in SpreadSheetEditorTableTrackingTest. The unchanged baseline edc6da723 reproduces the same failure with the same settings, and the class passes in isolation. The candidate ran 2,720 tests with one failure and six skipped. The baseline ran 2,719 with the same failure and six skipped. Required PR checks remain to be confirmed on the pushed candidate.
