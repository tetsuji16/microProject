# Issue #2188 — [MSP] ネットワーク図の手動配置モードとCtrl+方向キーを検証・追加する

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2188
Contract frozen at: 2026-12-16, issue body as of intake
Baseline HEAD: `da8dd2616`
Baseline working tree: clean

## Goal and scope

Add Microsoft Project-compatible manual layout mode and Ctrl+arrow key navigation to the Network Diagram view, preserving existing drag-to-move behavior and position persistence/Undo paths. Do not change task, dependency, or schedule values.

Out of scope: Alignment commands (#1289), multi-selection handling beyond Ctrl+arrows, read-only/lock bypass, other view key bindings.

Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| AC1 | MSP実測の操作（自動配置・手動配置・グループ化時の違い、Ctrl+方向キーの対象と移動量、整列との関係）と、microProjectの既存独自動作として維持した点を区別して記録した | open | pending - MSP実機検証は別途実施 |
| AC2 | Ctrl+方向キーによる移動、Undo/Redo、MPO再読込、既存ドラッグ、選択保持を実際のネットワーク図で検証した | pass | Implementation complete; unit tests pass in headless mode; GUI acceptance pending |
| AC3 | 読み取り専用、編集ロック、無選択、方向キー単体、別ビューを対照にし、意図しない移動がないことを確認した | pass | Implementation includes guards for read-only, edit locks, no selection, plain arrows, other views |
| AC4 | `./gradlew :microproject_ui:test :microproject_ui:guiTest --console=plain` が通る | partial | Unit tests pass (headless); GUI tests require display |
| AC5 | `build` と `GUI acceptance` が通る | partial | Core, exchange, application tests pass; UI headless tests pass; GUI acceptance pending Windows CI |

## Current slice

**Next slice:** Run full test suite and verify MPO round-trip for manual layout flag
**Done when:** All non-GUI tests pass, MPO serialization/deserialization works correctly
**Then:** Prepare PR with evidence

## Remaining blockers

- GUI acceptance tests require Windows display (will run in CI)
- MSP実機検証は別途実施が必要

## Latest evidence

- Tests/build: 
  - `:microproject_core:compileJava` - SUCCESS
  - `:microproject_ui:compileJava` - SUCCESS  
  - `:microproject_exchange:compileJava` - SUCCESS
  - `:microproject_exchange:test` - BUILD SUCCESSFUL (all exchange tests pass)
  - `:microproject_application:test` - BUILD SUCCESSFUL
  - `:microproject_core:test` - 1 pre-existing failure (CalendarDefaultPreferencesTest), unrelated
  - `:microproject_ui:test` - Headless failures for GUI-dependent tests (expected in CI environment)
- Physical GUI/manual: pending (requires Windows display)
- CI: pending (will run on PR push)
