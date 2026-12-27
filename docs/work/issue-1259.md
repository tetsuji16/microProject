<!-- MIT License | Copyright (c) 2026 microProject -->
# #1259 情報パネル

## 互換性と用途

[Project デスクトップの分割ビュー](https://support.microsoft.com/en-us/project/split-a-view-in-project-desktop)は上下に分かれ、上部の選択に下部が追従する。
[標準のフォーム](https://support.microsoft.com/en-us/project/overview-of-project-views)と情報ダイアログは従来通り利用できる。
右側への固定は公開資料で確認できないため、下部に別のビューを表示したまま名前を確認・変更するための microProject 独自拡張とする。
情報コマンドとダブルクリックはダイアログを開く。ダイアログ全体の埋め込みやタブの複製は行わない。

## 操作と編集契約

- ステータスバーの「情報パネル」で文書ごとに開閉する。初期状態は非表示。境界をドラッグして幅を調整でき、狭くすると入力欄とボタンも幅に合わせて縮む。ボタンの文字が欠ける幅より狭くはならない。高さが足りない場合は縦にスクロールできる。幅は開いている文書内だけで保持する。表示・非表示・リサイズで文書や Undo 履歴を変更しない。
- 上部のタスク表またはリソース表で実体のある行を一つ選ぶ。対象種別と名前を表示する。複数選択、未選択、空行、非対応ビューでは入力欄を隠す。読取専用と匿名表示では編集できない。
- 名前を入力して「適用」または Enter で確定する。「破棄」はモデルから再表示する。フォーカス移動だけでは確定しない。既存の表編集と同じ Undo/Redo と MPO 保存を利用する。
- 下書きがある状態で別の行・ビュー・文書に移るとき、パネルや文書を閉じるとき、保存・終了するときは適用・破棄・取消を選ぶ。取消は元の対象と下書きを維持し、別の文書のウィンドウをクリックしていた場合も、元のウィンドウの入力欄に戻る。空白名、対象の消失、元値の競合、権限の変更、通常の表編集での拒否では上書きしない。

## 責務

| 担当 | 共通化する処理と個別の処理 |
|---|---|
| SpreadSheet.singleSelectedNode | 表示行からモデルの単一ノードを取得。下部リソースフォームと共有。タスクフォームの複数選択時のリード行処理は維持 |
| SheetNameTarget | 元の表・ノード・実体を保持し、所有元・元値と編集可否を再確認。タスクの編集条件は下部フォームと共有 |
| SpreadSheetModel.writeEditableValueForNode | フィルと同じ書き込み経路。タスクは既存のコマンド経由、リソースは既存のノードモデル経由で更新 |
| DocumentFrame と文書コマンド | 選択通知、文書やビューを離れる前の確認、保存・終了時の確認 |
| InformationPane | 右側のレイアウト、幅、表示、入力途中の文字列、確認ダイアログ、取消時の選択復帰。計算・永続化・Undo は持たない |

## 実画面での確認

Windows の実画面で、マウスとキーボードの操作により確かめる。複数選択、未選択、読取専用、ウィンドウの最小化と、タスク検査の表示は、プログラムから状態を切り替える。

| 確かめること | 試験 |
|---|---|
| 別の文書のウィンドウをクリックしたときの取消・破棄・適用、もう一方の文書に変更が及ばないこと、1 回の Undo で戻ること | `InformationPaneGuiAcceptanceTest.clickingAnotherDocumentAsksAboutTheUnappliedName` |
| 2 つ目のウィンドウに下書きがあるときに、最小化しても取消で戻ること。空の名前は適用されず、直せるまま残ること | `InformationPaneGuiAcceptanceTest.aDraftInTheSecondWindowSurvivesMinimizingAndARefusedName` |
| 最小のウィンドウで開き、幅を変え、適用して閉じること。幅の変更で文書が未保存にならないこと | `InformationPaneGuiAcceptanceTest.theSmallestWindowKeepsEveryControlWithinReach` |
| 最小のウィンドウで、左にタスク検査を開いたまま使うこと。開き直しても幅が変わらないこと | `InformationPaneGuiAcceptanceTest.openingBesideTheTaskInspectorLeavesRoomForThePane` |
| ダブルクリックで開く情報ダイアログと、下部のタスク フォームを併用すること。古い下書きで新しい名前を上書きしないこと | `InformationPaneGuiAcceptanceTest.theDialogAndTheLowerFormKeepWorkingBesideThePane` |
| 選択の切替、Undo/Redo、MPO の保存と再読込、リソース、複数選択、未選択、読取専用 | `CellWrapGuiAcceptanceTest.informationPaneFollowsTaskAndCommitsOneUndoableName` |
| 共有するガントのビューを切り替える前の確認 | `CellWrapGuiAcceptanceTest.informationPaneResolvesDraftBeforeSharedGanttPresentationChanges` |
