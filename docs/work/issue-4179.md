<!-- MIT License. Copyright (c) 2026 microProject -->
# タスク表とガントの試験条件監査（#4179）

基準は b68f70a58 と本変更。対象はスタンドアロンの Project デスクトップ版。
[互換性目標](../msp-compatibility-goal.md) と [ロードマップ](../msp-compatibility-roadmap.md) のうち、表・ガント・両者の同期を扱う。
[既存の操作表](../task-table-gantt-operation-spec.md) の変更前の33行は一致系22、文書なし9、独自2。
これは従来の分類で、完全互換の達成率ではない。製品の仕様、アプリ固有の安全条件、今回通ったテストを区別する。

## 判定根拠

既存表の KB（シート・選択・時間軸）、EB（入力バー）、AT（挿入）、LT（リンク）、HS（日程）、SB（階層）のリンクと節を引き継ぐ。
[Microsoft のキー一覧](https://support.microsoft.com/en-us/accessibility/project/keyboard-shortcuts-for-project) は Desktop 部分を使用。
同じキーでもシート、入力バー、セル内エディタを区別する。Web 版の行削除を表の Ctrl+Delete に適用しない。
追加の出典は次のとおり。文書が規定しない座標・ロック・MPO・Undo 単位はローカル回帰条件とする。

- V [ガントの表・バー・リンク](https://support.microsoft.com/en-us/project/work-with-the-gantt-chart-view)、S [分割と再結合](https://support.microsoft.com/en-us/project/split-a-task)
- O [並べ替え](https://support.microsoft.com/en-us/project/sort-tasks-resources-or-dates-in-project-desktop)、[グループ化](https://support.microsoft.com/en-us/project/group-tasks-or-resources)、[フィルター](https://support.microsoft.com/en-us/project/filter-tasks-or-resources)
- B [計画と進捗の比較](https://support.microsoft.com/en-us/project/review-the-progress-of-your-schedule)、P [ビューの印刷](https://support.microsoft.com/en-us/project/print-a-view-or-report)
- L [リンク種別](https://support.microsoft.com/en-us/project/link-tasks-in-a-project)、H [日程計算と制約](https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes)
- X [プロジェクト間依存](https://support.microsoft.com/en-us/project/view-and-update-task-dependencies-links-across-projects)、[複数プロジェクトの既存証跡](../msp-verification-matrix.md)

## 操作表との照合

番号は既存表の先頭からの順序。出典・コマンド経路は同じ行の記述と合わせて読む。
U は UI 単体、C は core、R は実画面 Robot。○ は記載した条件で成功、△ は一部のみ、保留は今回の直接証跡なし。
「独自」「文書なし」の行で○でも MSP 一致の主張には使わない。
K は SpreadSheetKeyboardNavigationTest、M は TaskTableMicrosoftKeysGuiAcceptanceTest、I は TaskInformationRibbonGuiAcceptanceTest、E は TaskCellEditSelectionKeysGuiAcceptanceTest、T は GanttTimescaleKeysTest。
R のキー操作は下記のウィンドウ管理環境の制約を伴う。

|ID・出典|条件と期待値|結果とメソッド|
|---|---|---|
|01 AT|複数行を選びポップアップから挿入。選択行の上に同数追加し一括で戻す|R○ I.robotTaskPopupInsertAddsSelectedRowCountAboveSelectionAndOneUndoRevertsBatch|
|02 KB|表の Insert で新規行。編集中の上書き切替とは別|R△ 同上の Insert 経路。入力バーの上書きは未検証|
|03 KB|行途中の Home/End は最初・最後のフィールド|U○ K.homeAndEndMoveToTheFirstAndLastFieldOfTheRow|
|04 KB|Ctrl+Home/End は表の両隅。末尾の空入力行の扱いはローカル条件|U○ K.ctrlHomeAndCtrlEndMoveToTheCornersOfTheSheet|
|05 KB|Ctrl+左右で行端へ。選択も移る|U○ K.ctrlArrowKeysMoveToTheEdgesOfTheRowAndOfTheTaskList|
|06 KB|Ctrl+上下で列を保ち先頭・末尾へ|U○ K.ctrlArrowKeysMoveToTheEdgesOfTheRowAndOfTheTaskList|
|07 KB|矩形内の Tab と Enter は横・縦、Shift で逆方向。範囲外に出ない|U○ K.tabAndEnterTraverseOnlyTheRectangleWithoutChangingItsAnchors|
|08 KB|行選択を Shift+Backspace で活動セルへ縮小し編集を始めない|U○ K.shiftBackspaceReducesAWholeRowToItsActiveFieldWithoutEditing|
|09 KB|Shift+Space は行、Ctrl+Space は列のみ|R○ M.shiftSpaceCtrlSpaceAndCtrlShiftSpaceSelectRowColumnAndEverything|
|10 KB|Ctrl+Shift+Space は全行・全列|R○ M.shiftSpaceCtrlSpaceAndCtrlShiftSpaceSelectRowColumnAndEverything|
|11 独自|F8 で起点を維持し範囲を伸縮、Esc で終了|U○ K.f8ExtendsAndShrinksFromTheOriginalCellAndEscapeEndsTheMode|
|12 KB|テンキー Ctrl+マイナスで行を削除し Undo。上段キーは独自別名|R○ M.ctrlMinusOnTheNumpadAndTheTopRowDeleteTheSelectedRowAndUndoRestoresIt|
|13 KB|複数選択の Ctrl+D で先頭の値を下へ複写|R○ M.ctrlDFillsTheFirstSelectedCellDownTheSelection|
|14 KB|Esc は編集中の入力を先に取り消す|U○ StandaloneMpoChooserReplacementTest.visibleGanttEscapeCancelsAnExactEditorThenSplitThenPainter|
|15 KB|F5 は移動、Shift+F5 と Ctrl+F は検索を開く|R○ M.f5OpensGoToAndShiftF5AndCtrlFOpenFind|
|16 KB|時間軸の Alt+Home/End は余白を除くプロジェクト端。矢印はページ移動と別|U△ T.projectBoundsDoNotUsePaddedExtent、T.arrowAndPageUseDifferentHorizontalDistances。物理キーは未実行|
|17 KB|表の Ctrl+Delete は選択値のみ消去、行を保持し Undo/Redo。リセット値は規定外|R○ CanonicalProjectWindowGuiAcceptanceTest.robotCtrlDeleteClearsSelectedFieldWithoutDeletingItsTaskAndSupportsUndoRedo|
|18 KB|Shift+Home/End、Ctrl+Shift+Home/End/上下、Shift+PageUp/Down で起点から選択を拡張|U○ K.shiftHomeAndShiftEndExtendTheSelectionToTheFirstAndLastFieldOfTheRow、K.ctrlShiftHomeAndEndExtendTheSelectionToTheCornersOfTheInformation、K.ctrlShiftUpAndDownExtendTheSelectionToTheFirstAndLastRow、K.shiftPageDownAndPageUpExtendTheSelectionByOnePageWithoutLeavingTheTaskRows|
|19 EB|Shift+Home/End で文字列の端まで選択し表を動かさない|R△ E.selectionKeysWhileEditingSelectEditorTextAndLeaveTheTableAlone。セル内のみで入力バーは未検証|
|20 文書なし|編集中 Shift+左右は文字単位、表の範囲は不変|R○ E.selectionKeysWhileEditingSelectEditorTextAndLeaveTheTableAlone|
|21 文書なし|編集中 Ctrl+Shift+左右は単語単位|U○ K.selectionKeysWhileEditingSelectTheEditorTextOnly|
|22 文書なし|編集中 Ctrl+Shift+Home/End は文字列端まで選択|U○ K.selectionKeysWhileEditingSelectTheEditorTextOnly|
|23 文書なし|編集中 Ctrl+Home/End はキャレットだけを移す|U○ K.ctrlHomeAndEndWhileEditingMoveTheEditorCaretOnly|
|24 KB・LT|選択順で Ctrl+F2 リンク、Ctrl+Shift+F2 解除|R○ M.ctrlF2LinksTheSelectedTasksAndCtrlShiftF2UnlinksThem|
|25 HS|自動・FS・ラグ0。Aを1日から2日に変更するとBが火曜から水曜へ移動しCは不変。表・バー・Undo/Redo・MPO再読込を照合|R○ TaskTableGanttScenarioGuiAcceptanceTest.robotChangesPredecessorDurationAndTableGanttUndoRedoSaveAsAndReloadAgree|
|26 SB|要約アイコンで子を隠し再クリックで戻す|R○ M.outlineIconClickCollapsesAndExpandsTheSummaryTask|
|27 文書なし|単クリックで行と対象フィールドを選択|U△ K.anArrowKeyLeavesTheRowSelectedAndPaintedAsAClickDoes。実画面の全列は未確認|
|28 文書なし|Shift+クリックで連続、Ctrl+クリックで追加と除外|R○ 01 と M.ctrlClickAddsAndRemovesSingleRowsFromTheSelection|
|29 文書なし|右クリックから選択対象を削除し保存後にも反映|R○ I.robotRightClickTaskPopupDeleteUsesSharedRouteAndRoundTripsPersistence|
|30 文書なし|依存線ダブルクリックで対象の編集画面へ|保留。29の削除試験はこの入力の根拠にならず、対象リンクの同一性を今回未確認|
|31 文書なし|縦リンクドラッグで横軸は不変、意図した端ドラッグはスクロール|R△ GanttVerticalLinkEdgeGuiAcceptanceTest.slowVerticalDragKeepsTheTimeAxisWhileDeliberateHorizontalEdgeDragStillScrolls。空白と全線種のヒットは未確認|
|32 独自|分割待ちで物理 Esc を押し表示中の分割を解除|R○ GanttCompactBarAffordanceGuiAcceptanceTest.physicalRibbonEscapeAndTimelineToggleRetireTheExactVisibleSplit。登録数の検査だけでは不十分|
|33 KB|表・ガントにフォーカスした時だけ時間軸操作を許可し、エディタでは除外|U△ T.editorDisabledChartAndOtherViewsAreExcluded。物理 Alt の全経路は未確認|

## 操作表の外にある条件

[コマンド経路表](../COMMAND_ROUTE_MATRIX.md) の入口とモデル操作を区別する。G は TaskCommandGatewayTest、D は GanttBarDateDragGuiAcceptanceTest。
○の範囲は各行の期待値に限定する。表示だけの操作では保存結果を判定しない。変更操作でも明記のない Redo、再読込、選択復元、ロックの組合せは未検証。

|ID・出典|事前状態・操作と期待値|結果とメソッド|
|---|---|---|
|34 EB 参考|セル内の Alpha beta の beta 直前で Ctrl+Delete。末尾の語だけ消え、空白、編集位置、行の値を保持。取消後も同じセル|U○ K.ctrlDeleteInEditorDeletesOneWordAndCancelRestoresTheCell。Swing のキー処理であり物理入力バーは未確認|
|35 V・独自|複数セルの貼付で一つでも拒否なら変更を残さない。重複ルートはロック・選択変更前に拒否|U○ TaskSheetBulkEditRollbackTest.aPasteThatOneCellRefusesChangesNothing、G.duplicatePasteRootsAreRejectedBeforeLockAndSelectionChanges|
|36 V・独自|構造貼付で対象行を維持、一度の Undo と保存再読込を確認|U○ G.structuralTaskPasteUsesStableAnchorAndOneUndoAcrossSaveReload|
|37 SB・O|直前の兄弟の下にインデントして一括 Undo。フィルタ・ソート・グループ中の階層変更と非表示行がある状態の行移動を拒否|U○ G.outlineLevelCommandIndentsUnderThePrecedingSiblingAndOneUndoRestoresTheOutline、G.outlineLevelCommandRejectsIndentAndOutdentWhileFilterSortOrGroupIsActive、ViewNodeModelCacheAutoFilterTest.tasksCannotBeReorderedWhileAnAutoFilterHidesRows。通常の行移動後の保存は保留|
|38 O|グループ化・抽出後も安定順でモデル順を壊さない。再利用された行で旧範囲を巡回しない|U○ TaskSortFieldBoundaryProjectionTest.sortOrdersFilteredGroupedRowsStablyWithoutMutatingTheModel、K.filterRefreshDoesNotContinueTraversalOnTheTaskThatReusedTheOldRow|
|39 O・V|列移動・編集確定による再ソート後もタスクと列を追跡。不正な期間の Tab は下書きを保持|U○ K.columnReorderRetiresRangeTraversalAndRetainsTheSameActiveFieldAndTask、K.tabTracksTheTaskAndFieldIfCommittingReordersTheSheet、K.rejectedDurationTabKeepsItsDraftForCorrection|
|40 V・P|構造変更後の両ペインで行を一致させ、個別行高を画面と印刷に反映。バー位置とヒット先を照合|U○ ViewNodeModelCacheLifecycleTest.structuralChangesKeepTableAndGanttProjectionsOnTheSameStableRows、TaskGanttRowHeightSyncTest.defaultAndPerRowHeightsStayAlignedAcrossTableGanttAndPrintRenderer、GanttRendererSelectedRowTest.taskRowHitTestingAndBarPositionUsePerRowHeights|
|41 H|手動日程は再計算で保持。制約の種類・日付を変更し Undo/Redo|C○ ManualAndInactiveTaskSchedulingTest.manuallyScheduledDatesSurviveFullRecalculation、ScheduleServiceConstraintTest.setConstraintUpdatesTypeDateAndUndoRedo。自動は25、46|
|42 H・B|非稼働日の完了実績。手入力との一致と指定日自体の保持を別判定|U△ CcpmManagementTest.standardCalendarCompletionMatchesTypingTheSameDate。両経路が同じ日付に丸められる可能性は [#4175](https://github.com/tetsuji16/microProject/issues/4175)|
|43 L・H|自動の FS/SS/FF/SF で表から期間変更し後続の日付とバーを照合。FS の経過4時間と SS の負50%は固定日付・Undo/Redo で確認|R○ D.robotTaskTableEditsRecalculateLinkedBars、C○ TaskLinkAndBarScheduleTransitionsTest.finishToStartElapsedFourHourLagUsesFixedWallClockDatesAndUndoRedo、同.startToStartNegativeFiftyPercentLagUsesPredecessorDurationAndUndoRedo。全種別とラグの直積は未実行|
|44 L・V|水平線の出発・進入方向は FS 右右、SS 左右、FF 右左、SF 左左。近接時の縦矢印は別条件。中心100・幅12のマイルストーン右端は106|U○ DefaultGanttLinkRoutingTest.routesAllDependencyKindsFromSelectedBarEdgesToTheirTargetEdges、同.finishToStartUsesTargetBarFloorForNearbyVerticalArrow、GanttSelectionGeometrySupportTest.finishToStartLinkStartsAtTheVisibleMilestoneEdge、GanttAnnotationAndMilestoneGeometryTest.milestoneSelectionGeometryCases。座標は独自|
|45 V・B|要約バー中央のドラッグは不変。基準計画を重ねても行内に収める|U○ GanttSummaryBarDragTest.draggingTheMiddleOfASummaryBarChangesNothing、GanttBaselineBarLayoutTest.packedBaselineBarsStayInsideTheirRows|
|46 S・H|6月1日開始の計画で6月10日0時以降の3稼働日。水曜8時開始、金曜17時終了。木曜を分割すると月曜15日17時終了、開始と作業期間は保持。Undo/Redo と MPO で再照合|R○ D.robotRibbonSplitUsesRenderedDateCoordinatesWithUndoAndPersistence。2026年標準暦。制約下限と実開始を混同した旧判定は単独でも失敗|
|47 V・L・B|逆方向にバー移動で先行の選択・後続再計算、期間・進捗操作で Undo と保存を確認|R△ D.robotDragMovesBarAndRecalculatesFsSuccessor（Ff、Ss、Sf も実行）、D.robotResizeProgressUseStandaloneGanttWithUndoAndPersistence。全表セルの表示文字列までは保証しない|
|48 KB・V|ホイール拡大時に端点またはバー内の日付を維持。スクロール時に可視行外を描画しない|U○ GanttWheelZoomTest.wheelZoomInKeepsTheNearestVisibleTaskEdgeOrTheDateInsideTheBar、GanttRendererVisibilityTest.clipsAreBoundedToVisibleRowsBeforeCreatingAnIterator|
|49 P・B|印刷の進捗線を表示し進捗点とバー横の名前を重ねない|U○ GanttPrintViewSettingsTest.aProgressLineOfTheProjectIsPrinted、GanttPrintedNameAtProgressPointTest.onPaperANameBesideABarKeepsClearOfAProgressLinePoint。実機印刷は未実行|
|50 独自|読取専用の分割・階層変更と共同作業ロック下の階層・日程変更を拒否。変更と Undo を残さない|U○ GanttInteractorDragTest.splitModeCannotStartForReadOnlyProject、G.outlineLevelCommandRejectsReadOnlyAndCollaborationLockWithoutMutationOrUndo、G.ganttScheduleIntentRejectsCollaborationLockWithoutMutationOrUndoChange|
|51 X・独自|別プロジェクトで同じ UID の行を表示して並べ替え、選択・バー操作・保存先が他方に移らない|保留。G.restoringTaskSelectionConvertsCacheModelRowToSortedViewRow は単一投影の行変換だけでプロジェクト間の衝突を証明しない|

## 再現と判定範囲

Linux、JDK 25。下記の順にファイルを列挙し、各実行直後の JUnit XML を別々に集計した。118 ファイルは候補であり要件の母数ではない。

```sh
git ls-files '*Gantt*Test.java' '*TaskSheet*Test.java' '*SpreadSheet*Test.java' '*TaskCommandGatewayTest.java'
bash gradlew :microproject_ui:test --tests '*Gantt*' --tests '*TaskSheet*' --tests '*SpreadSheet*' --tests '*TaskCommandGatewayTest' -PtestTimeZone=UTC
bash gradlew :microproject_ui:test -PtestTimeZone=Asia/Tokyo
bash gradlew :microproject_core:test --tests '*ManualAndInactiveTaskSchedulingTest' --tests '*ScheduleServiceConstraintTest' --tests '*TaskLinkAndBar*Test' -PtestTimeZone=UTC
bash gradlew :microproject_ui:guiTest --tests '*TaskTableGanttScenarioGuiAcceptanceTest' --tests '*GanttVerticalLinkEdgeGuiAcceptanceTest'
```

- UTC の UI 抽出は1,205件、core 抽出は125件で失敗・エラー・skip 各0。東京の UI 全体は4,780件中16件 skip、失敗・エラー0。skip は合格から除外。対象集合が違うため全件の時差非依存は未証明。38、43、44のパラメータ・動的試験は XML のフィールド名、リンク種別、境界例名で照合した。
- 34、44の変更試験を UTC で個別指定して成功。隔離コピーで Ctrl 修飾を外す、右端を中心100にする、出発方向を逆転する変更を別々に入れ、順に34、44の右端、44の経路が失敗。異常を入れたコードは含めていない。46は変更前に単独・混合とも0時と8時の差で失敗し、修正後は日本語単独と英語の46・47計6件で成功。
- Xvfb の標準倍率で25・31は日英各2件成功。Fluxbox の日本語混合16件ではキー操作等8件が失敗。該当2クラスは Openbox で9件全件成功し、環境または順序への依存が残る。125%指定でも初回の31は画面生成待ちで失敗した。
- Linux では Java の画面倍率指定が125/150%でも実測変換は1倍。別コピーの GUI テスト JVM に flatlaf.uiScale を 1.25、1.5 と設定し、ウィンドウ生成後に UIScale.getUserScaleFactor() が指定値と等しいことを一時検査。Openbox、2560×1600、guiTestLocale が ja/en の各組合せで25・31の計8件成功。Windows の OS 倍率、全フォント、全操作と倍率・タイムゾーンの総当たりは未確認。
- フォント固有の [編集時の位置ずれ](https://github.com/tetsuji16/microProject/issues/4164) と [リボンの高さ](https://github.com/tetsuji16/microProject/issues/4166)、42は別管理。今回の結果から新たな製品差異とは確定できなかった。未確認条件は各△・保留欄に残す。
