<!-- MIT License. Copyright (c) 2026 microProject -->
# Issue #740 — UI と application の境界

進行中。基準は origin/master `24fecd489` の専用作業ツリー。
[親の受入条件](https://github.com/tetsuji16/microProject/issues/740#issuecomment-7646941820)を維持する。

| 条件 | 状態 | 根拠と残り |
|---|---|---|
| 保存・読込・交換・レポートの経路を統合 | 一部 | 復旧用オプションと CSV の出力先管理を移動。通常の開閉、リンク保存、旧 CCPM、生成が残る |
| 表示以外の直接依存を検査 | 一部 | ProjectInspectionProvider の実装を exchange に登録。UI の旧 CCPM 参照を解消してから Gradle 検査を追加 |
| 形式・出力・Undo・遷移の維持 | 未完 | ApplicationBoundaryTest で新旧復旧形式と CSV 失敗伝播を確認。実画面、保存再読込、候補コミットの CI は未確認 |
| #737 と #738 への統合 | 未完 | 既存のコマンドと完了通知を維持。#738 にはフレーム管理と EDT 制御を残す |

## 次の作業

ProjectLoadWorkflow に通常ファイルを開く前の検査と登録を集約する。検査失敗時の登録が 0 回、成功時が 1 回であることをテストする。
その後の順序と各 PR の証拠は親のチェックリストで追う。親を閉じる前に全経路を統合状態で確認する。
