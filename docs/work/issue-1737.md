# Issue #1737 — consistent recent-file navigation and opening

State: READY FOR REVIEW
Issue: https://github.com/tetsuji16/microProject/issues/1737
Contract: issue body `## 完了条件` (unchanged)
Baseline: `90d66b91a951b7597494ec61112a61d52d309941`

## Goal

Make the File > Open Recent Projects location focus the in-page list. Home and Open rows open only the clicked entry through the same document-loading path; blank space and right clicks do nothing, Enter opens the selected row.

## Acceptance and evidence

| ID | Result | Evidence |
|---|---|---|
| A1 | Pass | `ModernRibbonBackstageNavigationTest` and issue-prescribed Japanese Robot command keep Backstage open and focus the Open recent list. |
| A2 | Pass | `BackstageOpenPageTest` checks row, blank, right click and Enter; Japanese/English Robot checks Home row opens selected MPO, Open focuses list, and the same row activates its existing frame. |
| A3 | Pass | `MultipleLocalProjectOpenGuiAcceptanceTest.recentProjectSelectionKeepsExistingDirtyDocumentOpen` verifies no duplicate document and preserves the other dirty MPO in Japanese and English. |
| A4 | Pass | Physical route timed out before the fix with only the existing document frame; it passes after routing both entry points through `GraphicManager.openRecentProject`. |
| A5 | Pass | Focused and full UI tests, issue-prescribed Japanese GUI test (16 tests, 0 failures, 1 skipped), English Robot route, source inventory, and `git diff --check` pass. |
| A6 | Pending | Required PR checks. |

## Changes

- The Open page's Recent Projects location uses a local focus action; it no longer dispatches the file-opening command.
- The Home and Open recent lists share row hit-testing and activation. Clicks outside a row and right clicks do not open anything; Enter opens the selected value.
- `GraphicManager.openRecentProject` is the shared document loading method used by the existing File menu action and the Backstage row path.
- `RibbonTabGuiAcceptanceTest` now checks that the recent location button focuses the in-page list, matching its intended navigation behavior.

## Verification

- Focused Backstage contract tests: `:microproject_ui:test --tests '*BackstageOpenPageTest' --tests '*BackstageHomeAccountPageTest' --tests '*ModernRibbonBackstageNavigationTest' --console=plain` → BUILD SUCCESSFUL.
- Full UI suite: `:microproject_ui:test --console=plain` → BUILD SUCCESSFUL, 2,091 tests, 0 failures, 4 skipped.
- Issue GUI command: `:microproject_ui:guiTest --tests '*RibbonTabGuiAcceptanceTest' --tests '*MultipleLocalProjectOpenGuiAcceptanceTest.recentProjectSelectionKeepsExistingDirtyDocumentOpen' -PguiTestSuite=full -PguiTestLocale=ja --max-workers=1 --console=plain` → BUILD SUCCESSFUL, 16 tests, 0 failures, 1 skipped.
- Post-merge Japanese GUI route: `recentProjectSelectionKeepsExistingDirtyDocumentOpen` and `robotClicksEveryStandardRibbonCommandOnce` → BUILD SUCCESSFUL. English physical route: `recentProjectSelectionKeepsExistingDirtyDocumentOpen` → BUILD SUCCESSFUL.
- `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` → exit 0.
- `git diff --check` → clean.
