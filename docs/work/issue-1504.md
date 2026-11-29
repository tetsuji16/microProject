# Issue #1504 — costing と key の型・field 契約を維持してリファクタリング

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1504
Contract frozen at: issue body fetched 2026-11-29
Baseline HEAD: `99b082800`
Baseline working tree: clean

## Goal and scope

Document the existing contracts of the nine approved costing/earned-value/key interfaces while preserving configuration.xml class names, field IDs, accessor signatures, and behavior. This is a finite child slice of parent tracking issue #1002.

Out of scope: formula, field catalog, configuration identity/alias, or MPO/MPP/POD contract changes.
Blockers: CI build and GUI acceptance on the pushed PR candidate SHA.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Nine specified types refactored with configuration mappings unchanged | pass | `git diff` shows no XML or accessor signature changes |
| A2 | CostFields and EarnedValueTaskSpecific retained and configured | pass | `configuration.xml` lines 266, 293; field mappings retained |
| A3 | costing/earned-value results and HasKey/HasName public contracts unchanged | pass | Focused behavior tests pass; method declarations unchanged |
| A4 | focused, UID pin, and full core tests pass | pass | All three required commands pass on the final source content; baseline focused and UID commands also pass |
| A5 | <=10 changed files, <400 diff lines, clean diff check | pass | 10 files total including this packet; scoped source diff 136 changed lines; `git diff --check` empty |

## Current slice

**Next slice:** commit and push the reviewed change, create the Refs #1504 PR, and wait for required CI.
**Done when:** the PR candidate SHA passes `build` and `GUI acceptance`.
**Then:** continue with a remaining approved child of #1002.

## Remaining blockers

- PR CI on the candidate SHA: pending.
- Other #1002 acceptance rows remain outside this child slice.

## Latest evidence

- Baseline: `git fetch origin master`; latest SHA was `99b082800`, same as starting HEAD; working tree was clean.
- Baseline focused tests: `:microproject_core:test --tests "com.microproject.model.costing.EarnedValueCalculatorTest" --tests "com.microproject.model.costing.CostRateTablesTest" --tests "com.microproject.model.earnedvalue.EarnedValueIndicatorLabelTest" --console=plain` → BUILD SUCCESSFUL.
- Baseline UID test: `:microproject_core:test --tests "com.microproject.util.SerialVersionUidPinTest" --console=plain` → BUILD SUCCESSFUL.
- Post-change: focused, UID pin, and `:microproject_core:test --console=plain` → BUILD SUCCESSFUL (core suite in 50s).
- Static checks: configuration XML unchanged; `git diff --check` empty; nine source files changed, 136 lines; total PR file count including packet is 10.
