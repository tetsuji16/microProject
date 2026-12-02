# Issue #1736 — タスク表の既定の列見出しを一行で表示する

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1736
Contract frozen at: 2026-12-01, issue body revision at intake
Baseline HEAD: `ce2b373fac1cefa9379c4d5da741ab6edfccd6ee`
Baseline working tree: clean isolated worktree `C:/tmp/mp-1736-work`

## Goal and scope

New/default task and Gantt sheets start with readable one-line headers and widths; saved manual widths and explicit wrap preferences remain authoritative.

Out of scope: resource sheet, task body wrapping, MPO wire format, Microsoft Project compatibility claims.
Blockers: none; parent owns desktop Robot, push, PR, CI, merge.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | New Gantt/task sheets and default-layout docs show one-line headers fitting initial widths | open | pending |
| A2 | Japanese/English GUI manual wrapping and width adjustment work; MPO reload restores saved layout | open | desktop Robot and MPO route pending parent |
| A3 | New one-line-default regression test fails before and passes after fix | open | pending |
| A4 | UI tests, source inventory, diff check pass | open | pending |
| A5 | PR build and GUI acceptance pass | open | parent-owned CI |

## Current slice

**Next slice:** parent runs Japanese/English desktop Robot routes and MPO save/reload, then owns PR/CI/integration.
**Done when:** physical routes prove default one-line headers fit and popup wrapping/width/Undo/reload remain functional.
**Then:** integrate on the latest master candidate and close with exact-CI evidence.

## Remaining blockers

- A2 physical Japanese/English interaction and MPO reload evidence, parent-owned desktop run.
- A5 CI exact candidate SHA, parent-owned.

## Latest evidence

- Tests/build: focused tests and full `:microproject_ui:test` pass; `:microproject_ui:compileGuiTestJava` passes; source inventory and diff check pass. Local candidate pending commit/rebase.
- Physical GUI/manual: pending parent desktop Robot; do not run concurrently.
- CI: pending parent.
