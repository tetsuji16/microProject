# Issue #1768 — 終了日編集の Undo と Redo

[Issue #1768](https://github.com/tetsuji16/microProject/issues/1768)

基準コミットは `25b50a39333a014668890f39fae4768201091448`。独立した作業ツリーで検証する。

## 契約

終了日を確定した時点の対象タスクと依存先の日程、制約、モード、次の終了日編集に使う状態を、一回の履歴操作で復元する。Undo 後に同じ値を入れ直した場合は最初の入力と同じ日程になる。

## 実装境界

- `TaskSheetScheduleWorkflow` が日程の計算規則と失敗時の復元を担当する。
- タスク表のセル編集は `DefaultNodeModel` で既存のフィールド検証と更新通知を最後まで実行する。その前後を `ProjectTaskSnapshot` で記録し、`ScheduleEdit` に渡す。更新通知が保留されても後続タスクの再計算はコアで先に完了し、後続の日程を履歴に含める。
- `ProjectTaskSnapshot` は制約の種類も保持する。既存のタスク詳細バックアップから制約の日時を復元する。確定したプロジェクト終了日も復元する。
- ソースと同じタスク表経路で、実キー入力、Undo、Redo、Undo 後の再入力を検査する。

MPO をまたぐ編集状態の復元は [#1769](https://github.com/tetsuji16/microProject/issues/1769)、日程更新時のモード保持とガントからの再計算は [#1766](https://github.com/tetsuji16/microProject/issues/1766) で扱う。タスク表とガントのトランザクション統合は [#410](https://github.com/tetsuji16/microProject/issues/410) の計画に沿う。

## 証跡

- 基準コードで `finishCellHistoryRestoresDurationRuleAndCalculatedSchedule` は Undo 後の制約日が復元されず失敗した。
- 修正後の `TaskSheetScheduleWorkflowTest` は20件成功した。
- Windows の `TaskDateDependencyGuiAcceptanceTest` は 38 件成功した。

## 次の検証

コアとUIのモジュール試験およびPRの必須チェックを確認する。
