# Issue #1826 — Full-suite GUI physical-input failures

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1826
Contract frozen at: 2026-12-04
Baseline HEAD: `b4775e2d4`
Baseline working tree: clean apart from untracked scratch files

## Goal and scope

Make the two full-suite failures deterministic without changing product code:
the native title-bar close click must verify the pointer before dispatch, and
the IME reconversion probe must press Convert with the IME closed so the
product's explicit reopen route runs.

Out of scope: reconversion product behavior (#991, #1809), the separate IME
job (#1800), and the one-off failures seen only in the earlier run.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | `clickNativeTitleButton` reads the button bounds again and verifies the pointer is inside before pressing | Pass | `clickComponent` reuse; `DefaultFrameManagerGuiAcceptanceTest` passed |
| A2 | The reconversion probe closes the IME, then observes a composition or the unsupported message, and restores the IME state | Pass | `CanonicalProjectWindowGuiAcceptanceTest` passed; `ime-reconversion.txt` = `reconverted: トウキョウ, トウキョウ` |
| A3 | Both classes pass together; product code unchanged | Pass | `guiTest` run 2026-12-04; `git diff --stat origin/master -- 'modules/*/src/main'` empty |
| A4 | Full GUI suite on the branch no longer fails these two tests | Pending | |
| A5 | PR `build` and `GUI acceptance` | Pending | |

## Current slice

**Implemented:** the title-button click uses the hover-verified click helper;
the reconversion probe owns the IME open state and reports its state if the
probe observes neither outcome.

**Then:** dispatch the full GUI suite on this branch and record the result.

## Remaining blockers

- Full-suite evidence and PR checks.

## Latest evidence

- `./gradlew.bat :microproject_ui:guiTest --tests "com.microproject.ui.frame.CanonicalProjectWindowGuiAcceptanceTest" --tests "com.microproject.ui.frame.workspace.DefaultFrameManagerGuiAcceptanceTest" -PguiTestLocale=ja -PguiTestUiScale=1.0 --max-workers=1` → BUILD SUCCESSFUL.
- `git diff --check` → empty.
