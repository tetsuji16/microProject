# Issue #1733 — Critical Chain document view

State: IMPLEMENTED LOCALLY; PR / CI pending
Issue: https://github.com/tetsuji16/microProject/issues/1733
Contract frozen at: 2026-12-01, owner specification comment #issuecomment-7312997904
Baseline HEAD: `ce2b373fac1cefa9379c4d5da741ab6edfccd6ee`

## Scope
Route Critical Chain network into active document view while preserving graph, controls, export, and analysis lifecycle. No Critical Chain calculations or data format changes.

## Evidence
- Baseline clean.
- Baseline focused: ` .\gradlew.bat :microproject_ui:test --tests "*CriticalChain*" --tests "*RibbonStructureTest" --console=plain` — BUILD SUCCESSFUL (20 tests; baseline).
- Changed focused: ` .\gradlew.bat :microproject_ui:test --tests "*CriticalChain*" --tests "*RibbonStructureTest" --tests "*RibbonControlContractTest" --console=plain` — BUILD SUCCESSFUL.
- GUI test compile: ` .\gradlew.bat :microproject_ui:compileGuiTestJava --console=plain` — BUILD SUCCESSFUL.
- Test inventory: `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` — passed.
- Full UI suite: ` .\gradlew.bat :microproject_ui:test --console=plain` — 2084 tests completed, 2 failed (MspRibbonActivationDiffTest and MspRibbonControlKindDiffTest); Gradle also reported missing `in-progress-results-generic.bin`. Failures reflect contract CSV baseline rows for this button and require triage.
- `git diff --check` — passed.
- Robot acceptance in ja/en: not run locally per desktop-sharing constraint; CI evidence pending.

## Acceptance state
- Route and navigation assertion added to CriticalChainStatusDialogGuiAcceptanceTest.
- Unconfigured Configure/return assertion added.
- Dialog regression tests and focused tests pass.
- GUI acceptance and full-suite ribbon contract failures remain to resolve before PR.
