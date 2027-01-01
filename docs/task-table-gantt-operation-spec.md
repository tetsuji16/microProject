# タスク表とガントの操作: Microsoft 文書との照合

Issue: #2692。判定の根拠は Microsoft が公開している文書だけです (`AGENTS.md`)。インストール済みの Project は補助であり、
この表の判定には使っていません。確認日 2026-12-21、下の URL はいずれも HTTP 200 を返しました。

- [KB] <https://support.microsoft.com/en-us/accessibility/project/keyboard-shortcuts-for-project> 「Select and edit in a sheet view」
- [EB] <https://support.microsoft.com/ja-jp/accessibility/project/keyboard-shortcuts-for-project> 「入力バー内の選択と編集」 (2026-12-21 に HTTP 200 を確認)
- [AT] <https://support.microsoft.com/en-us/project/add-new-tasks> 「Insert a task between existing tasks」
- [LT] <https://support.microsoft.com/en-us/project/link-tasks-in-a-project> 「Link tasks」 (2026-12-22 に HTTP 200 を確認)
- [HS] <https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes> 「How do manual and automatic scheduling affect the schedule?」「Finish-to-start (FS)」 (2026-12-22 に HTTP 200 を確認)
- [SB] <https://support.microsoft.com/en-us/project/create-and-work-with-subtasks-and-summary-tasks-in-project-desktop> 「Show or hide subtasks」 (2026-12-22 に HTTP 200 を確認)

分類: **一致** = 文書どおり実装・検証済み。**差あり** = 文書にあるが未実装または異なる。**文書なし** = 文書が述べていない操作 (差があるとは判定しない)。
**独自** = 文書が述べていない microProject 独自の動作。
単クリック、Ctrl/Shift 選択、右クリック、ダブルクリック、ガントのバー・空白・依存線のヒットは、公開文書に記述がないため「文書なし」とし、
差があるとは判定しません (下の表の末尾)。貼り付けの繰り返し・拒否条件も同じです。本 issue 本文が担当として挙げる #410 / #411 / #2667 は、
2026-12-22 時点で内容が一致しません (#410 は rollback-capable model transactions、#411 は value-only task projections、#2667 は範囲選択で閉じ済み)。
文書で差を確認した操作がないため、担当を付け替える対象はありません。

| 動作 | Microsoft の文書 | microProject | 試験 | 分類 |
|---|---|---|---|---|
| 指定行の直前にタスクを挿入 | [AT] 「Select the row below where you want a new task to appear. Select Task > Task」。新しいタスクは選択行の上に入る | 従来は選択範囲の直後 (下) に入っていた (差あり)。リボン・Insert キー・右クリックの「挿入」は同じ `InsertTaskAction` を通るため、`TaskCommandRouter.insertTaskRows` の 1 か所を直し、選択した行数ぶんを選択範囲の先頭行の直前に 1 回の Undo で挿入する。自動リンクなし | `TaskInformationRibbonGuiAcceptanceTest.robotTaskPopupInsertAddsSelectedRowCountAboveSelectionAndOneUndoRevertsBatch` (Robot。Shift+クリック、右クリック、Undo/Redo、MPO 再読込) | 一致 (差あり→修正 #2692) |
| Insert キーでタスク追加 | [KB] Insert | `GraphicManager` が Insert を `ACTION_NEW` (= `ACTION_INSERT_TASK`) に割り当て。上と同じ経路 | `TaskInformationRibbonGuiAcceptanceTest` (行の選択なしで物理 Insert、同じテスト内) と `FreshProcessMpoRestartGuiAcceptanceTest.phaseOneOpensPodInTheUiAddsARowAndSavesAsMpo` (物理 Insert で 1 行増える) | 一致 |
| Home / End | [KB] 行の最初 / 最後の項目 | 同じ | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Ctrl+Home / Ctrl+End | [KB] 最初の行の最初の項目 / 最後の行の最後の項目 | 同じ (末尾は空入力行を除く) | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Ctrl+左 / Ctrl+右 | [KB] 行の最初 / 最後の項目 | 本 PR で対応 (従来は Swing 既定で、選択を動かさずフォーカスだけが動いた) | `SpreadSheetKeyboardNavigationTest` | 一致 (#2692) |
| Ctrl+上 / Ctrl+下 | [KB] 最初の行 / 最後の行 | 本 PR で対応。同じ項目のまま移動 | `SpreadSheetKeyboardNavigationTest` | 一致 (#2692) |
| Tab / Shift+Tab、Enter / Shift+Enter | [KB] 選択範囲内で右・左・下・上へ | 範囲内を巡回。範囲の基点は変えない | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Shift+Backspace | [KB] 選択を 1 項目に縮める | 同じ。編集は開始しない | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Shift+Space / Ctrl+Space | [KB] 行を選択 / 列を選択 | 同じキーを割り当て | `TaskTableMicrosoftKeysGuiAcceptanceTest.shiftSpaceCtrlSpaceAndCtrlShiftSpaceSelectRowColumnAndEverything` (Robot。物理キー。行・列の選択を表の選択状態で確認) | 一致 |
| Ctrl+Shift+Space | [KB] すべての行と列を選択 | すべてのタスク行と全列を選択 (空の入力行は含めない) | `TaskTableMicrosoftKeysGuiAcceptanceTest.shiftSpaceCtrlSpaceAndCtrlShiftSpaceSelectRowColumnAndEverything` (同上) | 一致 |
| F8 による範囲拡張 | 文書に記述なし (Excel 由来の操作) | F8 で拡張、Esc で終了 | `SpreadSheetKeyboardNavigationTest` | 独自 |
| Ctrl+マイナス (テンキー) | [KB] 選択項目のある行を削除 | 同じ。上段のマイナスも別名で受ける。表 (ETable) が Ctrl+マイナスを列幅の調整として先に受けて選択を消していたため、`SpreadSheet.processKeyBinding` で文書ルートの削除行が有効なときは譲る (#2692) | `TaskTableMicrosoftKeysGuiAcceptanceTest.ctrlMinusOnTheNumpadAndTheTopRowDeleteTheSelectedRowAndUndoRestoresIt` (Robot。テンキーと上段の両方、Undo で戻る) | 一致 (別名は独自) |
| Ctrl+D | [KB] 下方向へ埋める | `ACTION_FILL_DOWN` | `TaskTableMicrosoftKeysGuiAcceptanceTest.ctrlDFillsTheFirstSelectedCellDownTheSelection` (Robot。Shift+下で 3 行を選び、先頭の値が全行に入る) | 一致 |
| Esc | [KB] 入力を取り消す | 編集中はセル編集を取り消す。分割モードの解除は下記の独自操作 | `CommonTableEscapeKeyTest`、`GanttCompactBarAffordanceGuiAcceptanceTest.physicalRibbonEscapeAndTimelineToggleRetireTheExactVisibleSplit`、`StandaloneMpoChooserReplacementTest.visibleGanttEscapeCancelsAnExactEditorThenSplitThenPainter` | 一致 |
| F5 / Shift+F5 / Ctrl+F | [KB] 移動 (Go To) / 検索 | F5 = Go To (検索項目は ID)、Shift+F5 と Ctrl+F = 検索 (検索項目は現在の列) | `TaskTableMicrosoftKeysGuiAcceptanceTest.f5OpensGoToAndShiftF5AndCtrlFOpenFind` (Robot。物理キーでダイアログが開く) | 一致 |
| Alt+Home / Alt+End / Alt+左 / Alt+右 | [KB] タイムスケールを先頭・末尾・左・右へ | `GanttTimescaleKeys` | `GanttTimescaleKeysTest` | 一致 |
| Ctrl+Delete | [KB] 選択項目を消去またはリセット | 文書ルートの `ACTION_CLEAR_CONTENTS` に割り当て済み。行は削除せず、選択した範囲の値だけを消す。読み取り専用の列と空にできない列 (期間など) は変えない。1 回の Undo で範囲全体が戻る。「リセット」で戻す値は文書にないため、既定値へは戻さない (#2866 で決定) | `CanonicalProjectWindowGuiAcceptanceTest.robotCtrlDeleteClearsSelectedFieldWithoutDeletingItsTaskAndSupportsUndoRedo` (Robot。Undo/Redo つき)、`SpreadSheetMouseInteractionTest.clearContentsOverARangeKeepsTheReadOnlyColumnAndIsOneUndo` (範囲選択) | 一致 (リセットの値は文書なし) |
| Shift+Home / Shift+End、Ctrl+Shift+Home / End / 上 / 下、Shift+PageUp / PageDown | [KB] 選択を行の最初・最後の項目、最初の行の最初の項目・最後の行の最後の項目、最初・最後の行、1 ページ分だけ拡張 | 基点から移動側の端までの範囲に拡張し、移動側の端をアクティブなセルにする。末尾は空入力行を除く | `SpreadSheetKeyboardNavigationTest` | 一致 (#2867) |
| 編集中: Shift+Home / Shift+End | [EB] 「選択範囲を文字列の先頭まで拡張します」「選択範囲を文字列の末尾まで拡張します」 | エディタ内でカーソル位置から入力の先頭・末尾まで選択。表の選択、アクティブなセル、編集は変えない | `SpreadSheetKeyboardNavigationTest`、`TaskCellEditSelectionKeysGuiAcceptanceTest` | 参考 (セル内のみ確認。入力バーは未確認、#2873) |
| 編集中: Shift+左 / Shift+右 | 文書なし (入力バーの節に記述がない) | エディタ内で 1 文字ずつ選択を広げる・縮める (標準のテキスト編集)。表と編集は変えない | 同上 | 文書なし (#2873) |
| 編集中: Ctrl+Shift+左 / Ctrl+Shift+右 | 文書なし (OfficeArt テキストの Ctrl+左/右 は別機能) | エディタ内で 1 語ずつ選択を広げる・縮める (標準のテキスト編集)。表と編集は変えない | 同上 | 文書なし (#2873) |
| 編集中: Ctrl+Shift+Home / End | 文書なし (入力バーの節には Shift+Home / End だけ) | 1 行の入力では先頭・末尾まで選択。複数行のエディタでは全文の先頭・末尾まで (標準のテキスト編集)。表と編集は変えない | 同上 | 文書なし (#2873) |
| 編集中: Ctrl+Home / Ctrl+End | 文書なし (入力バーの節には記述がない) | エディタ内でカーソルを入力の先頭・末尾へ動かす (標準のテキスト編集)。表の選択、アクティブなセル、編集は変えない | 同上 | 文書なし (#2884) |
| Ctrl+F2 / Ctrl+Shift+F2 (リンク / 解除) | [KB] 割り当て | リボンと同じ経路。選択した順にリンクし、解除で外れる | `TaskTableMicrosoftKeysGuiAcceptanceTest.ctrlF2LinksTheSelectedTasksAndCtrlShiftF2UnlinksThem` (Robot。物理キー) | 一致 |
| FS リンク A→B (遅延 0) で A の期間を 1 日から 2 日にする | [LT] 「Dependencies drive the project schedule - once you link the tasks, every change you make to the predecessor affects the successor」。[HS] 自動スケジュールの FS は「successor ... is scheduled to begin as soon as the predecessor ... is scheduled to finish」。新しいタスクは「scheduled to start on the project's start date」でリンクのないタスクは動かない | B の開始が 6/4 08:00 から 6/5 08:00 に移り、C (関係なし) は 6/3 08:00 のまま。表、ガント、Undo/Redo、別名保存、再読込で同じ | `TaskTableGanttScenarioGuiAcceptanceTest.robotChangesPredecessorDurationAndTableGanttUndoRedoSaveAsAndReloadAgree` (2030-06-03 月曜、平日 08-12/13-17、例外なし。Asia/Tokyo と GMT で実行) | 一致 |
| 階層の開閉 (要約タスク左のボタン) | [SB] 「select the expand or collapse button to the left of the summary task name to show them or hide them」 | 要約タスクの左のアイコンで開閉。リボンの展開・折りたたみと同じ `CommandId.EXPAND` / `COLLAPSE` | `MicrosoftShortcutsRootPaneTest.expandAndCollapseShortcutVariantsShareOneCommandAction` (ショートカットの経路)、`TaskTableMicrosoftKeysGuiAcceptanceTest.outlineIconClickCollapsesAndExpandsTheSummaryTask` (Robot。アイコンの物理クリックで子タスクの行が隠れ、再クリックで戻る) | 一致 |
| タスク表の単クリック | 文書なし | 行を選び、名前などのセルにフォーカス | `TaskInformationRibbonGuiAcceptanceTest` ほか多数の Robot 試験 (クリックで選択) | 文書なし |
| Shift+クリック / Ctrl+クリックでの複数選択 | 文書なし | Shift+クリックで範囲、Ctrl+クリックで追加 | `TaskInformationRibbonGuiAcceptanceTest.robotTaskPopupInsertAddsSelectedRowCountAboveSelectionAndOneUndoRevertsBatch` (Shift+クリック)。Ctrl+クリックは `TaskTableMicrosoftKeysGuiAcceptanceTest.ctrlClickAddsAndRemovesSingleRowsFromTheSelection` (Robot。追加と、選択済みの行の除外) | 文書なし |
| 右クリックのメニュー | 文書なし | 行ごとのメニュー。コマンドはリボンと同じ経路 | `TaskInformationRibbonGuiAcceptanceTest.robotRightClickTaskPopupDeleteUsesSharedRouteAndRoundTripsPersistence` ほか `robotRightClickTaskPopup*` | 文書なし |
| ダブルクリック | 文書なし | 試験は依存線の編集 (`TaskInformationRibbonGuiAcceptanceTest` の `doubleClick`) | 同左 | 文書なし |
| ガントのバー・空白・依存線のヒット、ドラッグ | 文書なし | バーのヒット位置は描画位置と一致 (`TaskTableGanttScenarioGuiAcceptanceTest` の `barExtent`)。ドラッグで日付変更 | `GanttBarDateDragGuiAcceptanceTest` | 文書なし |
| ガントの分割モードを Esc で解除 | [分割の操作](https://support.microsoft.com/en-us/project/split-a-task) に Esc の規定なし | Esc で解除 | `GanttCompactBarAffordanceGuiAcceptanceTest.physicalRibbonEscapeAndTimelineToggleRetireTheExactVisibleSplit`、`StandaloneMpoChooserReplacementTest.visibleGanttEscapeCancelsAnExactEditorThenSplitThenPainter` | 独自 |
| 表とガントそれぞれにフォーカスしたときのキー操作 | [KB] 「Select and edit in a sheet view」(表) と「Alt+方向キー」(ガント) | 表のキーは上の各行、ガントは `GanttTimescaleKeys` | `SpreadSheetKeyboardNavigationTest`、`GanttTimescaleKeysTest` | 一致 |

[操作別の検証結果・追加条件・未確認範囲（#4179）](work/issue-4179.md)

## 結論

文書に書かれたセル移動 (Home / End、Ctrl+方向キー、Tab / Enter) は実装・検証済みです。Ctrl+方向キーは #2692 で追加しました。
文書で差を確認したのは、タスクの挿入位置 (文書は選択行の上、従来は下) でした。共通の経路を直し、Robot の回帰試験を更新しました。
Ctrl+Delete の動作は #2866 で決めました。範囲拡張キーは #2867 で、編集中の選択キーは #2873、編集中の Ctrl+Home / End は #2884 で確認しました。
2030-06-03 の FS 通し確認は `TaskTableGanttScenarioGuiAcceptanceTest` が担当します。
階層の開閉アイコン、Ctrl+クリック、Shift/Ctrl+Space、Ctrl+Shift+Space、Ctrl+マイナス、Ctrl+D、F5 / Shift+F5 / Ctrl+F、Ctrl+F2 / Ctrl+Shift+F2 は `TaskTableMicrosoftKeysGuiAcceptanceTest` の物理入力試験で確認しました。Ctrl+マイナスは表が先に受けて削除されない差が見つかり、#2692 で直しました。
