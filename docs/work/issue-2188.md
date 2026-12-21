# Issue #2188 — Network Diagram の手動配置と Ctrl+方向キー

State: DONE (文書照合は docs/network-diagram-layout-spec.md、差分は #2851)
Issue: https://github.com/tetsuji16/microProject/issues/2188
Contract frozen: 2026-12-16, issue body as of intake

## Goal and scope

選択したネットワーク図のボックスを Ctrl+方向キーで動かせるようにする。既存のドラッグ、
#1289 の整列、位置の保存（MPO の Network サイドカー）と Undo の経路をそのまま使い、
タスク・依存関係・日程は変えない。読み取り専用、他プロジェクトや編集できないタスク、
無選択では何も動かさない。方向キー単体のフォーカス移動、Shift+方向キーの選択拡張、
WBS/RBS 図のキー操作は変えない。

## MS Project の記録（文書のみ。実機では未測定）

Microsoft の「Keyboard shortcuts for Project」（2026-12-16 に確認）のネットワーク図の項:

- 方向キー: 別のボックスへ移動。Shift+方向キー: ボックスを選択に追加。
- Ctrl+方向キー: ボックスを移動。「先に手動配置を設定する必要がある」（書式 → レイアウト →
  「ボックスの手動配置を許可する」）。
- 1 回の移動量、グループ化されたビューでの挙動、整列コマンドの有効条件は文書に書かれていない。

issue の作業手順 1（Project Professional 2024 実機での自動・手動・グループ化時の記録）は
この PR では行っていない。完了条件の 1 つ目は未了として残す。

## microProject の既存独自動作として維持した点

- ドラッグでの移動は「手動配置を許可」の設定なしで常にできる（#1288 / #1343）。これを消さない
  ため、Ctrl+方向キーも同じ条件（編集できる図とタスク）で常に使える。MS Project のように
  手動配置の切替を前提にしない。
- 自動配置に戻すのは既存の「今すぐレイアウト」。手動配置モードの切替や、保存済み位置を
  無視する表示は追加しない（PR #2540 の最初の版にあったが、既存の位置が表示されなくなり
  既存試験が失敗したため外した）。
- 1 回の移動量は論理 10 ピクセル（`Network.NUDGE_STEP`）。MS Project の移動量は未測定。
- 複数選択はまとめて同じ量だけ動き、1 回のキー操作が 1 つの Undo になる。選択は保たれる。

## Acceptance

| ID | Requirement | State | Evidence |
|---|---|---|---|
| A1 | MSP実測の操作と、既存独自動作として維持した点を区別して記録 | pass | `docs/network-diagram-layout-spec.md`。AGENTS.md に従い実機測定ではなく Microsoft 公開文書で照合。文書との差は #2851 |
| A2 | Ctrl+方向キーの移動、Undo/Redo、MPO再読込、既存ドラッグ、選択保持 | pass | `NetworkNudgeTest`（移動・Undo/Redo・選択保持・MPO 保存と再読込・方向キー単体と Shift の割り当て）、`NetworkAlignGuiAcceptanceTest`（実画面で Ctrl+Right、Undo/Redo、選択保持）、既存の `NetworkManualPositionUndoTest`（ドラッグ） |
| A3 | 読み取り専用・無選択・別ビューの対照 | pass | `NetworkNudgeTest`（読み取り専用、無選択、WBS 図に割り当てなし） |
| A4 | `build` と `GUI acceptance` | pending | PR の CI |
