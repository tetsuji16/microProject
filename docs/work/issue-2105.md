# Issue #2105 — ui: タスク表とリソース表で罫線の扱いが非対称で、リソース表の設定が保存されない

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2105
Contract frozen at: 2026-12-09, issue body as fetched
Baseline HEAD: `d44572d75`
Baseline working tree: clean (untracked local scratch files only)

## Goal and scope

Give the resource sheet the same row-line ownership as the task sheet: the view keeps the
state, the workspace saves and restores it, and the global preference is only the initial
value of a sheet.

Out of scope: ガントのグリッド線ダイアログ（`GridlinesDialogBox`）、環境設定の項目追加・削除、
Task Usage / Resource Usage の罫線（`UsageDetailView` は別途保存済み）
Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| AC1 | リソース表で罫線を消して保存・再読込しても、消えたまま復元される（テストあり） | pass | `resourceViewGridlinesRoundTripsThroughTheSerializedWorkspace` |
| AC2 | 環境設定「表の行線を既定で表示」が、タスク表とリソース表の両方の初期値になる（テストあり） | pass | `rowLinesPreferenceSeedsBothTheTaskAndResourceSheets` |
| AC3 | 環境設定の他の項目を変更しても、表示中のタスク表・リソース表の罫線の有無が変わらない（テストあり） | pass | `changingAnotherPreferenceKeepsTheChosenSheetGridlines` |
| AC4 | タスク表とリソース表の罫線を別々に切り替えられ、一方の変更が他方に影響しない（テストあり） | pass | `taskAndResourceSheetGridlinesToggleIndependently` |
| AC5 | 追加した項目が null の古いワークスペースは、既定の表示で復元される | pass | 同上（`setGridLinesVisible(null)` 経路） |
| AC6 | `build` と `GUI acceptance` が通る | open | PR CI |

## Current slice

**Next slice:** Open the pull request and watch `build` and `GUI acceptance` on the head SHA.
**Done when:** Both required checks succeed.
**Then:** Merge and close with the evidence links.

## Remaining blockers

- AC6: required checks on the pushed head SHA

## Latest evidence

- Tests/build: `.\gradlew.bat :microproject_ui:test --tests "com.microproject.ui.frame.SheetFormatStateTest" --console=plain` → 21 tests, 0 failed; `.\gradlew.bat :microproject_ui:test --console=plain` → BUILD SUCCESSFUL
- Pre-fix: the three behaviour tests fail with the old `applySheetGridVisibility` / preference event code
- `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` → exit 0; `git diff --check` → empty
- Physical GUI/manual: pending (`GUI acceptance` CI)
- CI: pending
