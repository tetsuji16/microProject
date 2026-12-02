# Issue #1656 — preserve row order when outdenting a middle child

## Specification

The latest issue body and comments dated 2026-12-02 define the behavior. Keep the selected task's outline row and identity stable by moving the following unselected sibling cohort beneath it. Handle multiple and mixed-depth selections in original preorder. Reject read-only or collaboration-locked moved tasks and any change that creates an ancestor/descendant dependency. Apply the change atomically and preserve one-step Undo/Redo.

## Implementation

- `TaskOutdentPlan` computes one identity-based plan used by gateway preflight and the core hierarchy mutation.
- The gateway locks and reports the directly reparented task cohort while retaining existing result and lock resolution for other operations.
- The core edit records all changed parent/index positions and leaf schedule snapshots. Summary-to-leaf schedule restoration sees the final hierarchy snapshot.
- Existing GUI journey was extended to exercise physical outdent, Undo/Redo, and MPO reload. No GUI test implementation was duplicated.

## Evidence

| Check | Result |
|---|---|
| Pre-fix reproduction | `NodeIndentEditTest.outdentMiddleChildKeepsRowAndMovesFollowingSiblingCohortWithMultipleSelection` failed before the fix: IDs were `[1,2,5,3,6,4]` instead of `[1,2,3,4,5,6]`. Log: `C:/tmp/microproject-luna-1656/pre-fix-node-indent-test.log`. |
| Focused core | `NodeIndentEditTest`, `DefaultNodeModelTest`, and `ProjectHierarchyQueriesTest` passed. Log: `C:/tmp/microproject-luna-1656/final-focused-core.log`. Existing generic void-row outdent test passed. |
| Gateway contract | `TaskCommandGatewayTest` passed, including cohort order, Undo/Redo, read-only rejection, moved-task locking, and ancestor-dependency rejection. Log: `C:/tmp/microproject-luna-1656/gateway-outdent-contract-tests.log`. |
| Full core and UI | `.\gradlew.bat :microproject_core:test :microproject_ui:test --console=plain` passed; exit 0. Log: `C:/tmp/microproject-luna-1656/issue-core-ui-tests.log`. |
| Inventory | `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` passed; exit 0. Log: `C:/tmp/microproject-luna-1656/source-inventory.log`. |
| GUI Robot | Exact issue command `.\gradlew.bat :microproject_ui:guiTest --tests "*Indent*" --tests "*Outline*"` exited 1 after the desktop monitor detected foreground ChatGPT overlap (`GUI_ENVIRONMENT_CONTENDED`, PID 74112). This is environment contention, not passing GUI evidence. Log: `C:/tmp/microproject-luna-1656/issue-gui-robot.log`; report: `modules/microproject_ui/build/reports/tests/guiTest/index.html`. No app or display was manipulated. |
| Whitespace | Staged source diff check passed at implementation commit; final candidate check pending. |
| CI | No PR was opened; required build and GUI acceptance checks are pending. |

## Remaining work

The physical GUI journey has not been verified because a foreground desktop window overlapped the Robot test window. Rerun the exact GUI command only when the desktop is clear. Do not close or minimize user applications to obtain a pass.
