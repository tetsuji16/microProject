# Issue #1740 — remove unused presentation-dependent core classes

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1740
Contract frozen at: 2026-12-01 (issue body)
Baseline HEAD: `912d8991f7094f60cb4d0db7531960a512a4187d`
Baseline working tree: clean

## Goal and scope

Delete the three `microproject_core` classes that still reference `javax.swing.undo`
or `javax.swing.tree` but have no caller anywhere in `modules`, and remove their
six entries from `docs/architecture/core-presentation-debt.txt` together with the
`ClassRelocations` alias whose target disappears (parent #737, ADR-0004).

Out of scope: migrations of classes that still have callers (#1693, #1694), persisted
format changes, and the remaining graphic configuration and print boundaries.
Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Ledger has 193 reference lines, down from 199 | pass | 199 -> 193 counted with `grep -v '^#' ... | grep -c .` |
| A2 | No name of the three deleted classes remains in `modules` | pass | `git grep -nE "AssignmentSetFieldsEdit|FilteredNodeHierarchy|PredecessorTaskTree" -- modules` (0 matches) |
| A3 | No `ClassRelocations` entry points to a missing class | pass | all 104 targets resolve to an existing top-level class |
| A4 | Architecture gate and its fixtures pass | pass | `verifyArchitectureBoundaries verifyArchitectureBoundaryFixtures` BUILD SUCCESSFUL |
| A5 | Core tests pass | pass | `:microproject_core:test` BUILD SUCCESSFUL |
| A6 | Whitespace check is clean | pass | `git diff --cached --check` empty |
| A7 | Required CI passes | pass | PR #1742: `build`, `GUI acceptance`, `checklist`, `verify` (ubuntu/windows/macos) all pass |

## Current slice

**Next slice:** none in this issue; the three classes are deleted and the ledger updated.
**Done when:** A1-A7 hold.
**Then:** the parent issue's remaining areas (#1693 undo, #1694 tree, #1695 graphic
configuration, #1696 print) stay open.

## Remaining blockers

- A7 (CI on the pull request head)

## Latest evidence

- Tests/build: `verifyArchitectureBoundaries verifyArchitectureBoundaryFixtures`, plus
  `:microproject_core:test`, `:microproject_ui:compileJava`,
  `:microproject_exchange:compileJava`, `:microproject_application:compileJava`,
  `:microproject_reports:compileJava` all BUILD SUCCESSFUL (JDK 25, Windows).
- Physical GUI/manual: not applicable; no user-visible route changes.
- CI: PR #1742 `build`, `GUI acceptance`, `checklist`, `verify (ubuntu-latest)`, `verify (windows-latest)`, `verify (macos-latest)` passed.
