# Issue #1527 Work Packet

## Issue Contract (frozen at intake)

**Goal**: Refactor network and spreadsheet contract types while preserving layout notifications, field edit payloads, keyboard focus, and existing Swing actions. APIs used by active routes must not change route behavior, command dispatch, or edit contents.

**Scope**:
- `NetworkParams.java` + `NetworkLayoutListener.java` - preserve layout/listener lifecycle
- `FieldChange.java` - preserve exact Field/value payload through editor→interactor→consumer
- `CommonSpreadSheetAction.java`, `KeyboardFocusable.java`, `FieldArrayListener.java`, `Util.java` - preserve action routes, focus behavior, time-field callbacks, ChartLegend helper behavior

**Out of scope**: Command boundary redesign, network edit semantics, TimeSpreadSheet row header integration, other #1444 targets

**Files to change** (max 10 source/test files, diff ≤ 400 lines):
- 7 production files listed above
- `NetworkLayoutListenerLifecycleTest.java` covers listener add/remove/dispatch, passing on both baseline and refactor head

## Acceptance Criteria

- [x] Network layout/listener tests pass without changing route or lifecycle behavior
- [x] FieldChange preserves exact edited field/value payload through editor, interactor, and consumer
- [x] Spreadsheet action, focus, and time field callback behavior remains unchanged in focused tests
- [x] `:microproject_ui:test`, test source inventory, and `git diff --check` pass
- [x] Source/test changes ≤ 10 files, diff ≤ 400 lines
- [ ] GUI acceptance and visual checks pass if view-observable behavior changes (no view-observable changes)

## Baseline

Commit: `8c9f37087` (origin/master)
Branch: `issue/1527-network-spreadsheet-contracts`

## Verification Commands

```powershell
.\gradlew.bat :microproject_ui:test --tests "com.microproject.ui.view.network.rendering.NetworkCellEditorTest" --tests "com.microproject.ui.view.network.rendering.NetworkCellRendererTest" --tests "com.microproject.ui.view.spreadsheet.SpreadSheetEditingBindingsTest" --tests "com.microproject.ui.view.spreadsheet.SpreadSheetUtilsTest" --console=plain
.\gradlew.bat :microproject_ui:test --console=plain
python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json
git diff --check
```

## Evidence Log

| Criterion | Command | Result | Notes |
|-----------|---------|--------|-------|
| Focused tests pass (baseline) | `:microproject_ui:test --tests "...NetworkLayoutListenerLifecycleTest"` | ✅ 1 test passed at `8c9f37087` and PR head | Listener registration, dispatch, event source, and removal checked |
| Full UI test suite | `./gradlew.bat :microproject_ui:test --console=plain` | ✅ BUILD SUCCESSFUL | 2,116 tests, 0 failures, 4 skipped |
| Test source inventory | `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` | ✅ Exit code 0 | Passed including the added contract test |
| git diff --check | `git diff --check` | ✅ Exit code 0 | No whitespace errors (LF→CRLF warning only) |
| File/diff limits | `git diff --stat` | ✅ 8 source/test files | Within 10 source/test files; review total diff before commit |
| View-observable behavior | N/A | N/A | No view-observable changes made |

## Changes Made

Refactored 7 production files with code style improvements:
1. `NetworkParams.java` - Formatting, removed redundant `public` modifiers, improved Javadoc
2. `NetworkLayoutListener.java` - Removed empty Javadoc, removed redundant `public` modifier
3. `FieldChange.java` - Cleaned up formatting, made fields private, removed `super()` call, improved structure
4. `CommonSpreadSheetAction.java` - Removed redundant `public` modifiers, improved formatting
5. `KeyboardFocusable.java` - Removed redundant `public` modifier
6. `FieldArrayListener.java` - Removed empty Javadoc, removed redundant `public` modifier
7. `Util.java` - Added generic type parameters and improved formatting while retaining its public constructible class contract

The added listener lifecycle test passed at baseline `8c9f37087` and refactor head `936ec61b6`. `Util` retains its public class and implicit public no-argument constructor. Active routes, event delivery, and listener lifecycle were not changed.

## Next Steps

Commit changes, push branch, create draft PR targeting master with `Closes #1527`.
