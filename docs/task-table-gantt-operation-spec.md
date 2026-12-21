# タスク表とガントの操作: Microsoft 文書との照合

Issue: #2692。判定の根拠は Microsoft が公開している文書だけです (`AGENTS.md`)。インストール済みの Project は補助であり、
この表の判定には使っていません。確認日 2026-12-21、下の URL はいずれも HTTP 200 を返しました。

- [KB] <https://support.microsoft.com/en-us/accessibility/project/keyboard-shortcuts-for-project> 「Select and edit in a sheet view」
- [EB] <https://support.microsoft.com/ja-jp/accessibility/project/keyboard-shortcuts-for-project> 「入力バー内の選択と編集」 (2026-12-21 に HTTP 200 を確認)
- [AT] <https://support.microsoft.com/en-us/project/add-new-tasks> 「Insert a task between existing tasks」

分類: **一致** = 文書どおり実装・検証済み。**差あり** = 文書にあるが未実装または異なる。**独自** = 文書が述べていない microProject の動作。
マウス操作 (単クリック、Ctrl/Shift 選択、右クリック、ダブルクリック、ガントのバー・空白・依存線のヒット) と貼り付けの繰り返し・拒否条件は、
Microsoft の公開文書に記述がないため、この表では判定しません。実機での測定が必要で、#410 (貼り付け) と #411 (ガントのヒット判定) が担当します。

| 動作 | Microsoft の文書 | microProject | 試験 | 分類 |
|---|---|---|---|---|
| 指定行の直前にタスクを挿入 | [AT] 挿入したい位置の「下」の行を選び タスク > タスク。ID は自動で振り直され、前後とは自動リンクされない | 選択行の直前に挿入。ID 振り直し。自動リンクなし | `PasteInsertReportsFailedRowsTest` ほか、タスク挿入の既存試験 | 一致 |
| Insert キーでタスク追加 | [KB] Insert | `GraphicManager` が Insert を `ACTION_NEW` に割り当て | なし (コード上の割り当てだけ確認。キー経路の試験は未整備) | 一致 |
| Home / End | [KB] 行の最初 / 最後の項目 | 同じ | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Ctrl+Home / Ctrl+End | [KB] 最初の行の最初の項目 / 最後の行の最後の項目 | 同じ (末尾は空入力行を除く) | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Ctrl+左 / Ctrl+右 | [KB] 行の最初 / 最後の項目 | 本 PR で対応 (従来は Swing 既定で、選択を動かさずフォーカスだけが動いた) | `SpreadSheetKeyboardNavigationTest` | 一致 (#2692) |
| Ctrl+上 / Ctrl+下 | [KB] 最初の行 / 最後の行 | 本 PR で対応。同じ項目のまま移動 | `SpreadSheetKeyboardNavigationTest` | 一致 (#2692) |
| Tab / Shift+Tab、Enter / Shift+Enter | [KB] 選択範囲内で右・左・下・上へ | 範囲内を巡回。範囲の基点は変えない | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Shift+Backspace | [KB] 選択を 1 項目に縮める | 同じ。編集は開始しない | `SpreadSheetKeyboardNavigationTest` | 一致 |
| Shift+Space / Ctrl+Space | [KB] 行を選択 / 列を選択 | 同じキーを割り当て | なし (コード上の割り当てだけ確認。キー経路の試験は未整備) | 一致 |
| Ctrl+Shift+Space | [KB] すべての行と列を選択 | 割り当てあり | なし (コード上の割り当てだけ確認。キー経路の試験は未整備) | 一致 |
| F8 による範囲拡張 | 文書に記述なし (Excel 由来の操作) | F8 で拡張、Esc で終了 | `SpreadSheetKeyboardNavigationTest` | 独自 |
| Ctrl+マイナス (テンキー) | [KB] 選択項目のある行を削除 | 同じ。上段のマイナスも別名で受ける | なし (コード上の割り当てだけ確認。キー経路の試験は未整備) | 一致 (別名は独自) |
| Ctrl+D | [KB] 下方向へ埋める | `ACTION_FILL_DOWN` | なし (コード上の割り当てだけ確認。キー経路の試験は未整備) | 一致 |
| Esc | [KB] 入力を取り消す | 編集中はセル編集を取り消す。ガントの分割モードも Esc で解除 | `CommonTableEscapeKeyTest`、`GanttSplitModeExitTest` | 一致 |
| F5 / Shift+F5 / Ctrl+F | [KB] 移動 (Go To) / 検索 | F5 = Go To、Shift+F5 と Ctrl+F = 検索 | なし (コード上の割り当てだけ確認。キー経路の試験は未整備) | 一致 |
| Alt+Home / Alt+End / Alt+左 / Alt+右 | [KB] タイムスケールを先頭・末尾・左・右へ | `GanttTimescaleKeys` | `GanttTimescaleKeysTest` | 一致 |
| Ctrl+Delete | [KB] 選択項目を消去またはリセット | 割り当てなし (Delete のみ) | なし | 差あり (#2866) |
| Shift+Home / Shift+End、Ctrl+Shift+Home / End / 上 / 下、Shift+PageUp / PageDown | [KB] 選択を行の最初・最後の項目、最初の行の最初の項目・最後の行の最後の項目、最初・最後の行、1 ページ分だけ拡張 | 基点から移動側の端までの範囲に拡張し、移動側の端をアクティブなセルにする。末尾は空入力行を除く | `SpreadSheetKeyboardNavigationTest` | 一致 (#2867) |
| 編集中: Shift+Home / Shift+End | [EB] 「選択範囲を文字列の先頭まで拡張します」「選択範囲を文字列の末尾まで拡張します」 | エディタ内でカーソル位置から入力の先頭・末尾まで選択。表の選択、アクティブなセル、編集は変えない | `SpreadSheetKeyboardNavigationTest`、`TaskCellEditSelectionKeysGuiAcceptanceTest` | 一致 (#2873) |
| 編集中: Shift+左 / Shift+右 | 文書なし (入力バーの節に記述がない) | エディタ内で 1 文字ずつ選択を広げる・縮める (標準のテキスト編集)。表と編集は変えない | 同上 | 文書なし (#2873) |
| 編集中: Ctrl+Shift+左 / Ctrl+Shift+右 | 文書なし (OfficeArt テキストの Ctrl+左/右 は別機能) | エディタ内で 1 語ずつ選択を広げる・縮める (標準のテキスト編集)。表と編集は変えない | 同上 | 文書なし (#2873) |
| 編集中: Ctrl+Shift+Home / End | 文書なし (入力バーの節には Shift+Home / End だけ) | 1 行の入力では先頭・末尾まで選択。複数行のエディタでは全文の先頭・末尾まで (標準のテキスト編集)。表と編集は変えない | 同上 | 文書なし (#2873) |
| 編集中: Ctrl+Home / Ctrl+End | 文書なし (入力バーの節には記述がない) | エディタ内でカーソルを入力の先頭・末尾へ動かす (標準のテキスト編集)。表の選択、アクティブなセル、編集は変えない | 同上 | 文書なし (#2884) |
| Ctrl+F2 / Ctrl+Shift+F2 (リンク / 解除) | [KB] 割り当て | リボンと同じ経路。個別の試験は本表の範囲外 | 既存のリボン試験 | 未確認 |

## 結論

文書に書かれたセル移動 (Home / End、Ctrl+方向キー、Tab / Enter) は実装・検証済みです。Ctrl+方向キーは本 PR で追加しました。
ファイル形式と日程の結果は変えていません。Ctrl+Delete と範囲拡張キーの結果は#2866 に切り出しました。範囲拡張キーは #2867 で確認しました。編集中の選択キーは #2873、編集中の Ctrl+Home / End は #2884 で確認しました。
このコミットでは、Issue #2692 の「両製品の実機比較」のうちマウス操作・貼り付け・2030-06-03 の通し確認は未実施です。
