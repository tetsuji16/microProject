# Issue #1656 — preserve row order when outdenting a middle child

## Specification

The latest issue body and comments dated 2026-12-02 define the behavior. Keep the selected task's outline row and identity stable by moving the following unselected sibling cohort beneath it. Handle multiple and mixed-depth selections in original preorder. Reject read-only or collaboration-locked moved tasks and any change that creates an ancestor/descendant dependency. Apply the change atomically and preserve one-step Undo/Redo.

## Implementation

- `TaskOutdentPlan` computes one identity-based plan used by gateway preflight and the core hierarchy mutation.
- The gateway locks and reports the directly reparented task cohort while retaining existing result and lock resolution for other operations.
- The core edit records all changed parent/index positions and leaf schedule snapshots. Summary-to-leaf schedule restoration sees the final hierarchy snapshot.
- `NodeIndentEditTest.outdentKeepsBothSummaryDatesAndValidFinishStartDependency` verifies the valid B→D FS link, A/C summary dates after outdent, and C's original leaf schedule plus A's restored-child rollup after Undo.
- Existing GUI journey was extended to exercise physical outdent, Undo/Redo, and MPO reload. No GUI test implementation was duplicated.

## Evidence

| Check | Result |
|---|---|
| Pre-fix reproduction | `NodeIndentEditTest.outdentMiddleChildKeepsRowAndMovesFollowingSiblingCohortWithMultipleSelection` failed before the fix: IDs were `[1,2,5,3,6,4]` instead of `[1,2,3,4,5,6]`. Log: `C:/tmp/microproject-luna-1656/pre-fix-node-indent-test.log`. |
| Focused core | `NodeIndentEditTest`, `DefaultNodeModelTest`, and `ProjectHierarchyQueriesTest` passed. Log: `C:/tmp/microproject-luna-1656/final-focused-core.log`. Existing generic void-row outdent test passed. |
| Gateway contract | `TaskCommandGatewayTest` passed, including cohort order, Undo/Redo, read-only rejection, moved-task locking, and ancestor-dependency rejection. Log: `C:/tmp/microproject-luna-1656/gateway-outdent-contract-tests.log`. |
| Full core and UI | `.\gradlew.bat :microproject_core:test :microproject_ui:test --console=plain` passed; core 1,659 tests, 0 failures, 3 skipped; UI 2,107 tests, 0 failures, 4 skipped. Log: `C:/tmp/microproject-luna-1656/issue-core-ui-tests-final.log`. |
| Inventory | `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` passed; exit 0. Log: `C:/tmp/microproject-luna-1656/source-inventory-final.log`. |
| GUI issue command | First run exited 1 after the desktop monitor detected foreground ChatGPT overlap (`GUI_ENVIRONMENT_CONTENDED`, PID 74112), recorded in `C:/tmp/microproject-luna-1656/issue-gui-robot.log`. After the foreground cleared, the exact command passed 2 tests, but its combined wildcards did not select the outdent journey; log: `C:/tmp/microproject-luna-1656/issue-gui-robot-retry.log`. |
| Target physical journey | `.\gradlew.bat :microproject_ui:guiTest --tests '*robotNameCellIndentShortcutsRoundTripModelAndPersistence' --console=plain` passed 1 test, 0 failures, verifying row/IDs, cohort parent, Undo/Redo, and MPO reload. Log: `C:/tmp/microproject-luna-1656/issue-gui-outdent-journey.log`. |
| Summary/dependency regression | `NodeIndentEditTest.outdentKeepsBothSummaryDatesAndValidFinishStartDependency` passed; full core suite passed with 1,660 tests, 0 failures, 3 skipped. Logs: `C:/tmp/microproject-luna-1656/outdent-summary-dependency-focused.log` and `issue-core-after-summary-test.log`. |
| Inventory after added test | `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` passed; exit 0. Log: `C:/tmp/microproject-luna-1656/source-inventory-after-summary-test.log`. |
| Whitespace | `git diff --check`, `git diff --cached --check`, and `git show --check HEAD` passed with no output. Logs: `C:/tmp/microproject-luna-1656/diff-check-final.log`, `staged-diff-check-final.log`, and `head-commit-check-final.log`. |
| Checklist | `python scripts/check_pr_checklist.py --body-file <Temp PR body> --issue-body-file <Temp issue body>` passed; output `OK: all checkboxes and seven completion criteria have evidence`. |
| CI | No PR was opened; required build and GUI acceptance checks remain pending. |

## Remaining work

The physical outdent journey passed after the desktop became clear. Required PR CI checks remain pending. The first GUI attempt's environment-contended result remains in the evidence log; no app or display was manipulated.
