# Issue #1287 — Wrap Text 2/2

Base: `167c38de1636324ed3253dc9d4526df00867e094`; clean checkout; #1283/#1286 closed.
Scope: five sheet Format surfaces, field settings and column heading; viewport row geometry and native MPO-only settings. Manual row resize, POD, MPP and MSPDI writes outside scope.
Sources: [Microsoft Project Desktop support](https://support.microsoft.com/en-us/project/wrap-text-and-change-row-height-in-a-project-view-in-project-desktop) and [owner decision on native persistence/default](https://github.com/tetsuji16/microProject/issues/1287#issuecomment-7349658774). Microsoft documentation is not an installed-application measurement.

## Acceptance contract
- [ ] 5 つの書式タブに「文字列の折り返し」があり、選んだ列の折り返しを切り替える
- [ ] 折り返しの列で長い文字列の行が高くなり、Gantt のバーがその行に合う（テストあり）
- [ ] 列の挿入・削除・移動で折り返しの設定が列に付いて動く（テストあり）
- [ ] MPO で保存して開き直すと設定が残り、設定の無い既存ファイルは全列 false（テストあり）
- [ ] POD の読み書きに変更が無い
- [ ] `MISSING_CONTROLS` から `*/WrapText` の 5 エントリと `WRAP_TEXT` 定数が消え、`MspRibbonOrderDiffTest` が通る
- [ ] 必須チェック `build` と `GUI acceptance` が成功する

## Layout and native format

- Configure the visible field via one shared command; the heading menu has an explicit field while the ribbon uses the active cell or an explicit column selection. Field Settings commits all changed properties as one Undo.
- The Task Sheet and Gantt share the optional `layout.json` column bit. Task Usage, Resource Sheet and Resource Usage keep separate lists in the optional `microproject/sheet-column-wraps.json` entry. Missing entries and earlier MPO layouts open with cell wrapping off. POD and MSPDI do not acquire the setting.
- If a stale local save would overwrite either native wrap setting changed by another editor, use existing MPO conflict recovery; only Task Sheet body-wrap field IDs are compared, never unrelated column widths or alignment.
- Measure visible rows and bounded neighbors from the actual cell text/font/column content width on the EDT after coalesced invalidation. A sparse overlay leaves explicit geometry and task data unchanged; row-key reattachment keeps the task table, row headers, Gantt and Usage aligned. Usage keeps existing detail height and lets the last detail row absorb extra space.
- Print uses detached complete measurements, per-worker renderers and height indexes, and page bounds; the current visible range and previous scroll positions never influence output.

## Verification commands

- Gradle focused tests: core `SpreadSheetFieldArrayTest`; exchange `MpoFileImporterTest`; UI `RowHeightsTest`, `SheetWrapRowsTest`, `WrappedCellLabelTest`, `MspRibbonOrderDiffTest`, `RibbonStructureTest`, `RibbonButtonBehaviorTest`, `RibbonAndToolbarButtonTest`, `PrintDocumentFactoryTest`, `SpreadSheetColumnHeaderWrapTest`.
- `./gradlew :microproject_ui:guiTest --tests '*CellWrapGuiAcceptanceTest' -PguiTestLocale=en` and again with `ja`: physical Windows CI target. Local evidence uses installed application JARs with isolated Linux Xvfb and JUnit ConsoleLauncher, not an installed Microsoft Project.
