<!-- MIT License. Copyright (c) 2026 microProject -->
# Issue #740 — UI と application の境界

起点は master 24fecd489。#3408 の検証対象は 2c91adc31 に依存検査を加えたもの。
[親の受入条件](https://github.com/tetsuji16/microProject/issues/740#issuecomment-7646941820)を維持する。

| 条件 | 実装と証拠 |
|---|---|
| 保存・読込・交換・レポートを集約 | #3416 復旧設定と SPI、#3419 通常読込、#3422 旧 CCPM、#3425 生成と CSV、#3427 リンク保存、#3428 ワークスペースと復旧 |
| UI の依存を表示と入力に限定 | #3408 の verifyUiExchangeClasspath が UI の本番コンパイル時と実行時のグラフを検査。verifyArchitectureBoundaries と verifyArchitectureBoundaryFixtures が本番 Java の直接参照と重複実装を検査 |
| 形式・出力・Undo・画面遷移を維持 | GraphicManagerLinkedChildSaveTest、DesktopOpenDeliveryTest、LegacyReportBaselineTest、AutoRecoveryQueueAdmissionTest、RecoveryLoadCallbackTest。verifyPackagedFileImports は配布 JAR で MPO 保存再読込、MPP/POD 読込、CSV 出力と各プロバイダーの解決を確認 |
| #737 と #738 の分担 | core のポートを実装側で登録。既存のコマンド、EDT への完了通知、世代管理、フレーム選択は UI に残した。#738 でこの境界を利用できる |

## 統合確認

#3408 の PR で両 OS の build、GUI acceptance、checklist とレビュー結果を確認する。
親のチェックリストと索引 #1054 を同期し、検証したコミットを親に記録する。

## 独立した既存の不具合

#3426 で未登録 ID のフレーム復元を追跡する。#3407 では既存の選択結果を変えないため、
DefaultFrameManager の同期読込結果を破棄する挙動をテストで固定した。
