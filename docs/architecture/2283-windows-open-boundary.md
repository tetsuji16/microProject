# #2283 最初の移行単位：Windows の通常の「開く」

調査基準: `04b0907b14d6d6c9bd4e8d8ccbd59340ce5f1567`（初版 `78bc133e` から、`DesktopProjectOpenQueue` を通る現在の経路に更新）。ソースの責務と回帰証跡の台帳であり、出自・互換性や実画面合格の判定ではない。

| 経路 | 現在の境界 | 既存証跡・残作業 |
| --- | --- | --- |
| File → Open → Browse | UI `GraphicManager.OpenProjectAction` → `DocumentOpenCommands.chooseAndOpen`、`LocalSession.chooseFileNames` → UI のファイル選択サービス → `DocumentOpenCommands.queue`（起動引数・ドロップ・OS のファイル要求も同じ `DesktopProjectOpenQueue` に入る） | #398 対応済み。 `RibbonExternalCommandGuiAcceptanceTest` の Swing と Windows ネイティブのキャンセルは、ファイルを承認した場合を検証しない。 |
| 選択ファイル照合・受付 | UI `DesktopProjectOpenQueue` が選択時にファイルの同一性を固定し、`startQueuedProjectOpen` が `findFrameForProjectIdentity` で既存文書を確認。アプリケーションの `ProjectLoadWorkflow.prepareLoadOptions` / `preflightStandaloneFile` がロード設定と ZIP コンテナーの検査を担当。 | `ProjectLoadWorkflowTest` はコンテナー破損・正常等の単体契約を証明。既存の `findFrameForProjectIdentity`（`OpenProjectFileIdentity`）の同一ファイル判定を置き換えて重複させない。 |
| 読込・完了 | `ProjectFactory.openProject` から LoadOptions の完了通知を受けて UI がフレーム・コラボレーション初期化・次の選択ファイルを処理。 | #740 の段階移行。 `#2569/#2631` の EDT 境界と `#2168/#2645` の旧形式メタデータを先に取り込めるよう、今は変更しない。 |
| 配布物 | #2337 の実インストールと配布 MSI の SHA-256。 | 開発用 GUI 結果は代替証明にしない。この大規模整理自体は安定版の必須条件に追加しない。 |

## 確定すべき回帰テスト

1. 既存の本物の旧ライター標本 `modules/microproject_exchange/testdata/mpo/v024-1265-previous-writer.mpo` を独立した一時領域にコピーし、読取専用を設定する。README 記載の ZIP SHA-256 は `0cbb233d8836b472f80fbc8932cae99cc9858670a61ac1f4dc70e31b7c1dfdd8`。Windows で属性を解除するのは後片付け時のみ。破損標本は同一標本の末尾を切った別コピーとし、正常・破損の両方が作成できたことを ZIP 検査で確認する。
2. 独立した文書 A を開き、名前を変更して未保存の状態にする。通常の File → Open → Browse から破損コピーを承認し、拒否の表示を閉じる。A の文書 ID・タスク名・dirty・Undo の先頭が不変、新規文書なしを確認する。通常の File → Open → Browse を開き直し、正常な旧 MPO を物理操作で承認する。既知のタスクを表示し、A のタスクと未保存状態を再確認する。旧 MPO のバイトと読取専用属性は開いた直後と閉じた後に比較する。自動保存やリカバリーを使わない。
3. 二回目の chooser と異なり、一回の複数選択も個別に記録する。同じ受付に「破損→正常」の順が渡された場合、`DesktopProjectOpenQueue.drain` は同期 preflight 拒否（`start` が false）で受付枠を空けて次の要求へ進むため、正常ファイルは飛ばされない（コード観察。初版で懸念した飛ばしは現在の経路では起きない）。実画面試験では正常ファイルが開くことを確認し、複数選択 UI の並び順を仮定せず、実行時に渡された順序を記録する。
4. 最初に上記の実画面比較を追加。次に既存の `ProjectLoadWorkflow` へ受付結果（既に開いている・受付済み・同期拒否、さらに非同期完了）をまとめ、拒否も終端として扱う。UI は chooser、警告、EDT、ウィンドウを所有する。非同期失敗や既存文書フォーカスの順序を壊さない。起動引数と復旧は同じローダーを使う呼び出し元があるため、今回の切替対象には含めず、呼び出し箇所と既存テストだけを確認する。

ファイル名から出自を推定しない。標本・旧形式の識別子は実行時コードと別に管理し、既存の帰属情報・同梱ライセンスには変更を加えない。
