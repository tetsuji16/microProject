# Issue #2432 — MPO staging中のレイアウト変更で元ファイルを置換しない

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2432
Contract frozen at: 2026-12-13, issue body
Baseline HEAD: `11f8df15a` (origin/master)
Baseline working tree: clean

## Goal and scope

MPO の保存対象レイアウトがステージ中に変わった場合、置換前に保存を拒否し、元ファイルと未保存状態を維持する。

Out of scope: #2406 工数丸め、#2377 / #2380 依存ラグ
Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | staging中の列レイアウト変更でIOException、元のMPOバイト列と未保存状態を維持 | pass | `MpoTransactionBoundaryTest.columnLayoutChangedWhileStagingFailsBeforeReplacement`, focused run, 61 tests pass |
| A2 | 同値・別文書・元レイアウト復元の既存テストを維持 | pass | `MpoTransactionBoundaryTest`, 61 tests pass |
| A3 | exchange全テストとMPO/POD互換検証 | pass | `:microproject_exchange:test`, 1,059 tests pass |
| A4 | buildとGUI acceptance | pass | PR #2433 exact candidate SHA `339b55f5d`; Windows, Ubuntu, macOS Build and GUI acceptance passed |

## Current slice

**Next slice:** merge PR #2433.
**Done when:** required checks pass and all actionable review comments are fixed or answered; checks and review complete.
**Then:** update and recheck #2419, then return to #2406.

## Remaining blockers

- none; PR #2433 checks passed and no review comments were posted

## Latest evidence

- Tests/build: Windows JDK 25; focused `:microproject_exchange:test --tests "com.microproject.exchange.MpoTransactionBoundaryTest"` passed (61 tests, 0 failures); full `:microproject_exchange:test` passed (1,059 tests, 0 failures).
- Physical GUI/manual: not applicable; no user-visible route changed.
- CI: `build`, `GUI acceptance`, checklist, and Windows / Ubuntu / macOS verification passed on PR #2433 head `339b55f5d`.
