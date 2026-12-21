# ネットワーク図の配置と Ctrl+方向キー: Microsoft 文書との照合

Issue: #2188。判定の根拠は Microsoft が公開している文書だけです (`AGENTS.md`)。実機の Project は補助であり、
この表の判定には使っていません。確認日 2026-12-21、下の URL はいずれも HTTP 200 を返しました。

- [KB] <https://support.microsoft.com/en-us/accessibility/project/keyboard-shortcuts-for-project> 「Use a Network Diagram」
- [ND] <https://support.microsoft.com/en-us/project/create-a-network-diagram-in-project-desktop> 「Automatically / Manually change the way the boxes are laid out」

分類: **MSP 文書あり** = 上の文書に書かれている。**独自 / 文書なし** = microProject の拡張、または文書が何も述べていない。

| 動作 | Microsoft の文書 | microProject | 試験 | 分類 |
|---|---|---|---|---|
| 自動配置の指定 (書式 > レイアウトの箱の配置・整列・間隔・高さ・幅) | [ND] 「Box Layout」で選ぶ | 既存の Layout 設定 (`NetworkParams`) | 既存の表示設定の試験 | MSP 文書あり |
| 手動配置の許可 | [ND] 書式 > レイアウト >「Allow manual box positioning」を選んでからドラッグ。[KB] Ctrl+方向キーの前提 | 切替なし。編集できる図では常にドラッグ・Ctrl+方向キーで動く (#1288 / #1343 の挙動を維持) | `NetworkManualPositionUndoTest`、`NetworkNudgeTest` | 差あり: 独自 (常時許可)。切替は #2851 で判断 |
| Ctrl+方向キーでボックスを動かす | [KB] 「Move a Network Diagram box」(手動配置が前提) | 選択ボックスを 1 回 10 論理 px (`Network.NUDGE_STEP`) 動かす。複数選択は同量、1 操作 = 1 Undo | `NetworkNudgeTest`、`NetworkAlignGuiAcceptanceTest` | キー自体は MSP 文書あり。移動量は文書なし |
| 方向キー単体で別ボックスへ | [KB] 「Move to a different box」 | 変更なし (選択移動) | `NetworkNudgeTest` (割り当て確認) | MSP 文書あり |
| Shift+方向キーで選択に追加 | [KB] 「Add boxes to the selection」 | 変更なし (配置は動かない) | `NetworkNudgeTest`、`NetworkAlignGuiAcceptanceTest` | MSP 文書あり |
| Ctrl+Home / Ctrl+End / Home / End で端のボックスへ | [KB] 最上・最下・最左・最右のボックス | 割り当てなし | なし | 未対応 (#2851) |
| グループ化したタスクの配置 | [ND] 「grouped tasks are positioned automatically」。変えるにはグループ化を解除 | 図はグループ化を見ず、グループ化中も移動できる | なし | 文書と差の可能性。#2851 で判断 |
| 手動で動かした後の再配置 | [ND] 右クリック「Layout Related Tasks Now」(関連タスク・サブタスクのみ) | 全体を戻す「今すぐレイアウト」のみ (Undo 可) | `NetworkManualPositionUndoTest`、`NetworkCalendarRibbonGuiAcceptanceTest` | 全体版は MSP の Layout Now 相当。関連タスク版は未対応 (#2851) |
| 位置の保存・MPO 再読込 | 文書に記述なし | MPO の Network サイドカー。旧形式は開くだけでは書き換えない | `NetworkNudgeTest` (保存と再読込) | 独自 / 文書なし |
| Undo / Redo | 文書に記述なし | 既存の編集経路。移動は 1 キー操作 = 1 Undo | `NetworkNudgeTest`、`NetworkManualPositionUndoTest` | 独自 / 文書なし |
| 読み取り専用・無選択・WBS/RBS 図では動かさない | 文書に記述なし | 何も動かさず Undo 履歴も変えない | `NetworkNudgeTest` | 独自 / 文書なし |
| 整列コマンド (#1289) の有効条件 | 文書に記述なし | 複数選択で有効 | `NetworkAlignGuiAcceptanceTest` | 独自 / 文書なし |

## 結論

文書に書かれた Ctrl+方向キー、方向キー、Shift+方向キーは実装・検証済みです。文書と異なる点 (手動配置の切替がない、
関連タスクのレイアウトがない、Home/End 系キー、グループ化時の扱い) は削除や制限をせず、#2851 に切り出しました。
移動量、グループ化時の整列コマンドの有効条件のように文書が述べていない点は、この文書では断定しません。
