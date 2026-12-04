# Issue #1826 — Full-suite GUI physical-input failures

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1826
Contract frozen at: 2026-12-04
Baseline HEAD: `b4775e2d4`
Baseline working tree: clean apart from untracked scratch files

## Goal and scope

Make the two full-suite failures deterministic: the native title-bar close
click verifies the pointer before dispatch, the IME probe presses Convert with
the IME closed, and a reconversion that the IME accepts but never starts is
reported instead of silently doing nothing.

Out of scope: reconversion product behavior beyond the missing report (#991,
#1809), the separate IME job (#1800), and the one-off monkey stall.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | `clickNativeTitleButton` verifies the pointer and re-reads the bounds before pressing | Pass | full run 47347321562: `DefaultFrameManagerGuiAcceptanceTest` passed |
| A2 | The reconversion probe closes the IME, then observes a composition or the unsupported message | Pass | `japaneseIme=true; compositionEnabled=true` diagnostic proved the request reached the product |
| A3 | A `TRUE` IMM32 result without a composition event reports the unsupported message and keeps the text | Pass | `WindowsImeReconversion` timeout stays armed; `EditorSelectionBehaviorTest` passed |
| A4 | Both classes pass together | Pass | local `guiTest` 2026-12-04 |
| A5 | Full GUI suite on the branch no longer fails these two tests | Pending | second dispatch |
| A6 | PR `build` and `GUI acceptance` | Pending | |

## Current slice

**Implemented:** hover-verified title-button clicks, a closed-IME probe with
state diagnostics, and the timeout that survives an accepted-but-silent
reconversion request.

**Then:** dispatch the full suite again and record both classes.

## Remaining blockers

- Full-suite evidence for the IME fix and the PR checks.

## Latest evidence

- Full run 47347321562 (`a33d900c2`): frame test passed; IME failed with
  `japaneseIme=true; compositionEnabled=true; editing=true; status='準備完了'`,
  proving the request reached the product and the silent-success path.
- `./gradlew.bat :microproject_ui:test --tests "...EditorSelectionBehaviorTest"` → BUILD SUCCESSFUL.
- `./gradlew.bat :microproject_ui:guiTest --tests "...CanonicalProjectWindowGuiAcceptanceTest"` → BUILD SUCCESSFUL; `ime-reconversion.txt` = `reconverted: トウキョウ, トウキョウ`.
