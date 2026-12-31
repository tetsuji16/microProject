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
| #4049 | 版付きMPO保存、旧版互換 | 実装中 | MpoPlanGenerationsRoundTripTest、MpoFormatVersionTest |
| #4050 | 実績の順序に依存しない復元 | 未着手 | 5日枠で0→20→40→60→20% |
| #4051–#4055 | 表から計画・調整・振り返り | 未着手 | 初期5列、資源未評価、3グラフ、関連行への移動 |
| #4056–#4057 | 任意の期間短縮 | 未着手 | 36日から24日と余裕6日 |
| #4058 | 実操作と再起動 | 未着手 | 日英独、逐次と一括の照合 |

## Current slice

**Next slice:** #4049 のMPOF 5.0保存契約、旧版互換、観測IDを検証する。
**Done when:** 再保存でも適用時の計画と観測の対応が保たれ、破損した世代を拒否する。
**Then:** #4050 で完了日から再構成した履歴を検証する。
