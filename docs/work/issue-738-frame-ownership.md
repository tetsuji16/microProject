# #738 画面と文書の責務

対象は `com.microproject.ui.frame.GraphicManager`。行数は末尾の改行を含む行で数える。

責務ごとの移管先、残す理由、現在の件数と行数は `docs/architecture/graphic-manager-responsibilities.md` にある。
以下は #738 の前半（#3436 まで）の記録として残す。

| 責務 | 所有者 | GraphicManager に残す境界 |
|---|---|---|
| 新規文書 | StarterProjectTemplate がローカライズした定義と日数解析を担当 | ProjectFactory で文書を作り、同じウィンドウの addProjectFrame を使う |
| 選択と情報表示 | InformationSelectionResolver がフレーム単位で対象を確定。InformationDialogCoordinator と AssignmentDialogCoordinator が表示 | 編集終了前のスナップショットを有効判定と実行に共用。選択なし、複数、列見出し、割当を区別する |
| ウィンドウとビュー | GraphicManagerRegistry が登録を管理。DefaultFrameManager がフレームを保持 | コンテナ、アクティブ文書、メニューの結線をフレーム生成時に行う |
| ワークスペース | WorkspaceTransferStore が再構築中の受け渡しを担当 | 既存の Workspace の型名と直列化 ID を保ち、テーマとフレーム状態を一緒に復元する |
| 開く・保存 | ProjectLoadWorkflow と ProjectDocumentWorkflow が前処理を担当。RecentProjectStore が履歴を保持 | UI の確認、対象文書の特定、成功時の履歴反映と復旧スナップショット破棄 |
| 復旧 | AutoRecoveryManager がスナップショットからの読込と完了通知を所有 | 対象ウィンドウの利用者キー、openProject、破棄後の初期化防止を渡す |
| 終了・再起動 | ApplicationRestartCoordinator と AutoRecoveryManager | 通常終了と画面再構築で復旧管理の引き継ぎを分ける |

## 変更履歴

| 変更後 | 行数 | 差分 |
|---|---:|---:|
| 開始時 | 8049 | 0 |
| テンプレート定義 | 7996 | −53 |
| 情報コマンドの対象判定 | 7914 | −82 |
| 復旧コールバック | 7896 | −18 |

## 回帰確認

- GraphicManagerTemplateParseTest で不正な期間と列不足の扱いを確認する。
- AssignmentInformationGuiAcceptanceTest で選択した割当と表示先の同一性を確認する。
- RecoveryLoadCallbackTest で非同期成功、読込失敗、初期化例外の完了回数を確認する。
- 実画面では二文書を開き、選択後に編集を確定し、対象の情報を表示して Undo する。保存・再読込後も相手の文書が変化しないことを確認する。画面再構築と通常終了のそれぞれで復旧通知を数える。

この時点では実画面の検証を完了していなかった。最後の分割で、新規、複数文書、切替、終了、最近のファイル、
開く、保存、ダイアログ、Undo、再読込の Robot 試験をまとめて実行し、結果を PR の本文に記録した。
