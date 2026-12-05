# Issue #2023 — exchange 8 パッケージ循環の棚卸しと reports の model↔render 解消

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2023
Contract frozen at: issue body as opened (child 2 of #1868)
Baseline HEAD: `f5b1cd128`
Baseline working tree: clean

## Goal and scope

Record the measured exchange and reports package cycles with a decision per edge, cut the reports `model` → `render` edge and the exchange `mpxj` → `xlsx` edge, and add module leaf gates that fail on a reverse edge.

Out of scope: `serialize` ↔ `mpx.converter`, the `ImportedCalendarService` edges, the core 55-package component, the ui packages.
Blockers: none. The remaining exchange edges need the format-adapter normalization decision (#1874).

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | inventory doc: 8 packages, 23 edges, 2 reports cycle edges with decisions | pass | `docs/architecture/package-cycle-inventory.md` (26 exchange rows, 23 decisions), reports 4 rows |
| A2 | no `com.microproject.reports.render` reference from `reports.model`/`reports.text` | pass | `git grep` → 0 件 |
| A3 | no `com.microproject.exchange.xlsx` reference from `exchange.mpxj` | pass | `git grep` → 0 件 |
| A4 | a temporary `reports.text` → `reports.render` file fails the gate, removal passes | pass | gate exit 1 with `forbidden package 'com.microproject.reports.render'`; exit 0 after removal |
| A5 | reports/exchange tests and ui compile pass | pass | reports 14, exchange 478, 0 failures; `:microproject_ui:compileJava` |
| A6 | `git diff --check` empty | pass | exit 0 |

## Current slice

**Next slice:** PR の必須チェック (`build`・`GUI acceptance`・`checklist`) を待つ。
**Done when:** 3 つとも成功する。
**Then:** #2023 を閉じ、#1868 の子 3 に進む。

## Remaining blockers

- PR の CI 結果（ローカルでは確認できない）。

## Latest evidence

- Tests/build: `verifyArchitectureBoundaries verifyArchitectureBoundaryFixtures verifyNamingConventions` → BUILD SUCCESSFUL; `:microproject_reports:test :microproject_exchange:test :microproject_ui:compileJava` → BUILD SUCCESSFUL (reports 14, exchange 478, 0 failures)
- Physical GUI/manual: not applicable (no user-visible route changed)
- CI: pending on the pull request head
