<!-- MIT License | Copyright (c) 2026 microProject -->
# [#2283](https://github.com/tetsuji16/microProject/issues/2283) レガシー実装の段階移行

進行中。2027-01-02 の本文とコメント、基準 master `4fc7008cf46125275f418ef495b7488f1dedcef6`。別のクリーンな作業ツリーで検証。

## 完了条件と証跡

| 条件 | 状態 | 確認結果と残件 |
|---|---|---|
| 出自と帰属 | 一部 | #3717 の更新版と照合。下記の追加分と未判定行を調査する。packaging/licenses の追跡対象21件は変更なし。個々の帰属と配布内容の照合は未了。 |
| 代替経路・回帰・旧実装除去 | 一部 | 下表の受付処理は移行済み。旧経路の呼出しと配布 JAR の残存確認は未了。 |
| 独自機能・互換性 | 一部 | 旧 MPO、表の Undo、CCPM 履歴の比較試験に合格。旧識別子の許可表と exchange/testdata の標本は削除候補に含めない。 |
| Windows 配布版と必須 CI | 未確認 | #2337 の[成功記録](https://github.com/tetsuji16/microProject/actions/runs/52050623088)は `c3ee9eedf`。今回の候補コミット・製品版数・MSI SHA-256 と一致する証跡、必須チェックが必要。 |

## #3717 との差分

[更新版 TSV](https://github.com/tetsuji16/microProject/blob/2109933df8f75e7705eec958e6c5d9fb181e5966/docs/audit/3717-production-java.tsv) の path 列は1,545件、重複なし。
基準の git ls-files modules から /src/main/java/ 以下の .java を抽出すると1,548件。
表だけにあるパスは0件。次の3件は本番側のみで、出自は未判定。追加されたことだけで独自実装とは判定しない。

- core の schedule/ccpm/CriticalChainDailyWorkService.java
- ui の ui/view/spreadsheet/common/transfer/ExplicitHtmlTaskList.java
- ui の ui/view/views/CcpmDailyWorkPanel.java

## 移行順と現在の境界

[初期の Windows Open 台帳](../architecture/2283-windows-open-boundary.md) の受付部分を以下で更新する。

| 入口 | 現在の責務と次の比較先 | 回帰試験 |
|---|---|---|
| 通常の開く | #2111 の DesktopProjectOpenQueue が順序と重複を管理。#3464 で分離した DocumentOpenCommands.startQueuedProjectOpen は既存フレームを選択し、明示選択時の修復を扱う。#3403 の ProjectLoadWorkflow.prepareStandaloneOpen が検査後にのみ登録し Prepared / Rejected を返す。ここを再実装せず、次に既存文書選択と非同期完了の判定を比較する。 | DesktopProjectOpenQueueContractTest、ProjectLoadWorkflowTest |
| 新規・保存・復旧 | NewDocumentCommands、DocumentSaveCommands、DocumentCloseCommands から文書所有者と明示保存の境界を追う。復旧初期化は #3407 の ProjectLoadWorkflow.initializeRecovery と照合する。 | NewProjectManagerGuiAcceptanceTest、NewMpoAutoSaveReopenSaveGuiAcceptanceTest、AutoRecoveryGuiAcceptanceTest |
| タスク表・ガント・CCPM | 表編集とバー操作の確定時に同じタスクの Undo/Redo と再読込結果を比較してから編集経路を統合する。履歴と日程計算の変更は分離する。 | TaskSheetUndoRoundTripTest、GanttBarDateDragGuiAcceptanceTest、CriticalChainBufferHistoryServiceTest |

## 今回の検証と次の一手

- `:microproject_application:test --tests '*ProjectLoadWorkflowTest' :microproject_ui:test --tests '*DesktopProjectOpenQueueContractTest'` 12件合格。新規2例では開始処理の false を模擬し、同一選択と選び直しで後続が進み、拒否したパスだけ再受付できることを確認。
- `:microproject_exchange:test --tests '*MpoHistoricalFixtureTest' --tests '*TaskSheetUndoRoundTripTest' :microproject_core:test --tests '*CriticalChainBufferHistoryServiceTest'` 33件合格。
- 次は Windows の通常のファイル選択で破損コピーを拒否後、読取専用の v024-1265-previous-writer.mpo コピーを選び直す Robot 試験を追加する。原標本の SHA-256 は初期台帳と一致。別文書の未保存編集・Undo 先頭、旧標本の既知タスク、開いた直後と閉じた後のバイト列・属性を確認してから製品経路を変更する。今回 GUI 試験は未実施。
