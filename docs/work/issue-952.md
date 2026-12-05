# Issue #952 — UI raw collections: menu/resource and chart

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/952
Contract frozen at: 2026-12-04
Baseline HEAD: `b4775e2d4`
Baseline working tree: clean apart from untracked scratch files

## Goal and scope

Convert the fixed raw-collection candidates in `ui.menu.resource` and
`ui.view.chart` to typed declarations without changing the menu, tool-bar, or
chart-selection behavior.

Out of scope: the remaining 81 raw collections in other UI packages, raw
`JList` fields, and the skipped core DTO candidates 13–17.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| S1 | `ResourceManager.getStringList` returns `List<String>`; `MenuFactory` and `ToolBarFactory` declare `List<String>` and drop the `(String)` casts | Pass | `ResourceManagerStringListTest`, `:microproject_ui:test` |
| S2 | `ChartLegend` declares `List<Resource>` for both selection lists and `setTreeSelection`, with no raw element variable | Pass | `:microproject_ui:test` |
| S3 | `./gradlew.bat :microproject_ui:test` and `git diff --check` succeed | Pass | local run 2026-12-04 |
| S4 | PR `build` and `GUI acceptance` | Pending | |

## Current slice

**Implemented:** eight raw declarations in four files, plus a typed-token unit
test for the shared `getStringList` contract.

**Then:** the remaining UI packages in the issue's package table, largest
first (`ui.view.model.cache` 37, `ui.view.graph` 11).

## Remaining blockers

- The rest of the fixed raw-collection list is still open; #952 stays open.

## Latest evidence

- `./gradlew.bat :microproject_ui:test --console=plain` → BUILD SUCCESSFUL.
- `git diff --check` → empty.
- Detection after the change: no match for the fixed raw-collection pattern in
  `ui/menu/resource` or `ui/view/chart/ChartLegend.java`.
