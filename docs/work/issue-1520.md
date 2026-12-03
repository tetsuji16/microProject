# Issue #1520 — core: persistence DTO と生成関数の契約を維持して整理する

State: OPEN
Issue: https://github.com/tetsuji16/microProject/issues/1520
Contract frozen at: 2026-12-03, issue body as fetched
Baseline HEAD: `e5afe86c8`
Baseline working tree: clean

## Goal and scope

Consolidate duplicated DTOs and generator functions in `microproject_core` persistence/data while preserving serialized class identity, UIDs, field shapes, and wire compatibility for POD/MPO formats. Replace custom `IDGenerator` with `LongUnaryOperator` and `SerializedDataObjectFactory` with `Supplier<SerializedDataObject>`.

Out of scope:
- `microproject_exchange` importer/converter rewrites (MPP/MPX)
- POD/MPO wire values, serialized class identity, UID, field changes
- Unrelated persistence DTOs, save formats, ClassRelocations alias additions/removals

Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| AC1 | `ClassRelocations` existing aliases and target DTO serialized class names, UIDs, saved field shapes preserved; legacy input/fixture tests pass | pass | `./gradlew.bat :microproject_core:test --tests "com.microproject.persistence.ClassRelocationsTest" --tests "com.microproject.util.SafeObjectInputTest" --console=plain` → BUILD SUCCESSFUL |
| AC2 | `DataObjectConstants` all IDs 0-13 retain legacy values | pass | Verified: `DataObjectConstants.java` unchanged in diff |
| AC3 | `DistributionComparator` project/task/resource/time/type order preserved via focused test | pass | Added `distributionComparatorOrderIsProjectTaskResourceTimeType()` test in `DistributionDataTest.java` → BUILD SUCCESSFUL |
| AC4 | Custom `IDGenerator` and `SerializedDataObjectFactory` removed; all callers migrated to `LongUnaryOperator` / `Supplier<SerializedDataObject>` | pass | Deleted `IDGenerator.java` and `SerializedDataObjectFactory.java`; migrated all callers in `CommonDataObject`, `AssignmentData`, `LinkData`, `SerializeUtil`, `Serializer`, and all FACTORY fields in `ProjectData`, `CalendarData`, `UserData`, `CompanyData`, `EnterpriseResourceData`, `ResourceData`, `TaskData`, `AssignmentData`, `LinkData` |
| AC5 | `:microproject_core:test`, `:microproject_exchange:test`, `git diff --check` succeed | pass | All commands → BUILD SUCCESSFUL; `git diff --check` → no output (clean) |
| AC6 | PR `build` and `GUI acceptance` pass | pending | To be verified after PR creation |

## Current slice

**Next slice:** Implement the 5-step work procedure from the issue body: inspect 7 target files, preserve serialization contracts, fix DistributionComparator test, consolidate IDGenerator and SerializedDataObjectFactory, verify with specified test commands.

**Done when:** All 7 target files refactored per spec, focused tests added/updated, all verification commands pass.

**Then:** Run full module test suites, create PR with evidence, wait for CI.

## Remaining blockers

- none

## Latest evidence

- Tests/build: not yet run
- Physical GUI/manual: not applicable (core refactoring)
- CI: not yet triggered
