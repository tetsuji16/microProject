# Issue #1603 — Ribbon height in GUI monkey runs

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1603
Contract frozen at: 2026-11-29, issue body (no comments)
Baseline HEAD: `ba9b07a82258eb35291976cda12c38f1ffdd2817` (skeleton commit from `99b082800`)
Baseline working tree: clean in the implementation worktree

## Goal and scope

Observe the ribbon height in GUI monkey runs and report a violation when it changes within the same display state (display mode plus whether command bands are shown), so a random run can produce `minimal.json`. Ctrl+F1 collapsing changes the state and is not a violation.

Out of scope: finding or fixing the cause of a height change (a separate issue with `minimal.json` if found), and production (`src/main`) ribbon code.
Blockers: required hosted checks on the final pushed candidate SHA.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | `:microproject_ui:compileGuiTestJava` is BUILD SUCCESSFUL | pass | Local run on `84527b6b8`: BUILD SUCCESSFUL in 1m 16s |
| A2 | `:microproject_ui:guiMonkey -PguiMonkeySeeds=3` is BUILD SUCCESSFUL; 3 seeds have `"violation" : null` | pass | Local run on `84527b6b8`: BUILD SUCCESSFUL in 5m 34s; `monkey/summary.json` seeds 1–3 each `violation: null` |
| A3 | `step` events record `"ribbon":{"state":...,"height":...}` | pass | `events.jsonl`: 90 lines with `ribbon` (state `ALWAYS_SHOW, bands shown`, height 197) |
| A4 | `GuiMonkeyInvariants.STATE_IDS` contains `ribbon-height` | pass | `git grep -n "RIBBON_HEIGHT" -- modules/microproject_ui/src/guiTest` lists the constant, `IDS`, `STATE_IDS`, `checkState` and `GuiMonkeyRun` |
| A5 | `docs/gui-run-harness.md` table has a `ribbon-height` row | pass | `git grep -n "ribbon-height" -- docs/gui-run-harness.md`: lines 123 and 134 |
| A6 | `git diff --check origin/master...HEAD` is empty | pass | Exit 0, no output; functional diff is 4 files from the skeleton commit |
| A7 | `build` and `GUI acceptance` pass | pending | Hosted checks on the pushed candidate SHA |

## Current slice

**Next slice:** Push the reviewed candidate and wait for the required hosted checks.
**Done when:** `build` and `GUI acceptance` pass on the pushed candidate SHA, then merge the PR and confirm issue closure.
**Then:** Merge the PR and confirm issue closure.

## Remaining blockers

- Required hosted checks on the final pushed candidate SHA.

## Latest evidence

- Tests/build: `:microproject_ui:compileGuiTestJava` and `:microproject_ui:guiMonkey -PguiMonkeySeeds=3` passed locally on `84527b6b8`; `git diff --check` empty.
- Physical GUI/manual: `guiMonkey` drives the real Swing window with Robot; 30 steps per seed, no ribbon-height violation.
- CI: Pending push of the final candidate.
