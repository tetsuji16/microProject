<!-- Copyright (c) 2026 microProject | SPDX-License-Identifier: MIT -->
# Issue #4047 — タスク表から始めるCCPM

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/4047
Contract frozen at: 2026-12-31
Baseline HEAD: `f5d2e1529`
Baseline working tree: clean

## Goal and scope

末端作業1件で開始し、後から担当・依存関係を追加できるようにする。
固定計画と実績による推定、現在予測、手動観測を区別する。
PODの変更や従来のMPOからの基準捏造は対象外。

## Acceptance

| ID | 必要な結果 | 状態 | 根拠 |
|---|---|---|---|
| #4048 | 適用・再適用・クリア・Undoで根拠を保持 | 完了 (#4076) | CriticalChainServiceTest、FrozenCalendarTest |
| #4049 | 版付きMPO保存、旧版互換 | 完了 (#4092) | MpoPlanGenerationsRoundTripTest、MpoFormatVersionTest |
| #4050 | 実績の順序に依存しない復元 | 完了 (#4093) | 5日枠で0→20→40→60→20% |
| #4051–#4055 | 表から計画・調整・振り返り | 実装中 (#4051) | 初期5列、資源未評価、3グラフ、関連行への移動 |
| #4056–#4057 | 任意の期間短縮 | 試算のレビュー中 (#4094) | 36日から24日と余裕6日 |
| #4058 | 実操作と再起動 | 未着手 | 日英独、逐次と一括の照合 |

## Current slice

**Next slice:** #4051 の管理表示を通常のタスク表に接続する。
**Done when:** 担当や先行のない末端作業1件から完了を記録でき、表示切替で元の列と選択が戻る。
**Then:** #4052・#4053・#4055 で差分、推奨順、推移を同じ表から確認する。
