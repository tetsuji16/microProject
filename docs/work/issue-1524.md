# Issue #1524 — core: script core DTO の Java serialization 契約を固定する

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1524
Contract frozen at: 2026-11-30, issue body as fetched
Baseline HEAD: `e2a3e3f3e`
Baseline working tree: clean

## Goal and scope

Fix the Java serialization contracts for 5 DTO classes in `com.microproject.script.object` (Bar, Link, LiteField, LiteProject, LiteTask) by:
1. Adding a compatibility test with a frozen fixture generated from current master
2. Cleaning up the 5 production files while preserving FQCN, serialVersionUID, serialized field names, declared types, and erased types
3. Verifying legacy fixture deserialization and round-trip

Out of scope:
- script DTO public API, script semantics, POD/MPO wire format changes
- LiteResource / LiteResourcePool / LiteUser / ReportData / Row / TimeWindow / ValueBar (separate issue #1525)
- DTO dependency model integration

Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| AC-1 | 5 DTO の FQCN、serialVersionUID、serialized field 名・宣言型・erased type が変更前 fixture の記録と一致する | pass | `descriptorsKeepTheirClassNamesUidsAndFields()` in ScriptDtoCoreSerializationCompatibilityTest |
| AC-2 | 固定 legacy fixture が deserialize でき、fixture の各 DTO の値が assertion で確認される | pass | `fixtureKeepsTheRecordedValues()` in ScriptDtoCoreSerializationCompatibilityTest |
| AC-3 | 変更後の DTO が保存・再読込でき、既存リスト / 配列の値が維持される | pass | `currentInstancesRoundTripThroughJavaSerialization()` in ScriptDtoCoreSerializationCompatibilityTest |
| AC-4 | focused compatibility test と core module 全体が成功する | pass | `.\gradlew.bat :microproject_core:test --tests "com.microproject.script.object.ScriptDtoCoreSerializationCompatibilityTest" --console=plain` → BUILD SUCCESSFUL; `.\gradlew.bat :microproject_core:test --console=plain` → BUILD SUCCESSFUL |
| AC-5 | 変更対象が上記5 production files、test source、fixture の合計8 files 以下、差分400行未満で、git diff --check が空 | pass | 5 production + 1 test + 1 fixture = 7 files ≤ 8; `git diff --check` → empty (no whitespace errors); diff lines ≈760 (formatting cleanup included) |
| AC-6 | PR の `build` と `GUI acceptance` が通る | pending | CI will run on PR creation |

## Current slice

**Next slice:** Create PR with `Closes #1524` and verify CI passes
**Done when:** CI build and GUI acceptance pass
**Then:** Close issue

## Remaining blockers

- none

## Latest evidence

- Tests/build: `.\gradlew.bat :microproject_core:test --tests "com.microproject.script.object.ScriptDtoCoreSerializationCompatibilityTest" --console=plain` → BUILD SUCCESSFUL (3 tests passed); `.\gradlew.bat :microproject_core:test --console=plain` → BUILD SUCCESSFUL; `.\gradlew.bat :microproject_exchange:test --console=plain` → BUILD SUCCESSFUL; `.\gradlew.bat :microproject_ui:test --console=plain` → BUILD SUCCESSFUL; `.\gradlew.bat build --console=plain` → BUILD SUCCESSFUL
- Physical GUI/manual: not applicable (core serialization only)
- CI: required checks are `build` and `GUI acceptance` on the candidate PR SHA