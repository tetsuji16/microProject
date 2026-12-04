# Issue #1826 — Full-suite GUI physical-input failures

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1826
Contract frozen at: 2026-12-04
Baseline HEAD: `b4775e2d4`
Baseline working tree: clean apart from untracked scratch files

## Goal and scope

Make the two full-suite failures deterministic: the native title-bar close
click verifies the pointer before dispatch, the IME probe presses Convert with
the IME closed, and a reconversion that the IME accepts but never shows is
reported instead of silently doing nothing.

Out of scope: reconversion product behavior beyond the missing report (#991,
#1809), the separate IME job (#1800), the one-off monkey stall, and the
date-entry expectations that #1824 / PR #1825 own.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | `clickNativeTitleButton` verifies the pointer and re-reads the bounds before pressing | Pass | full run 47360023540: all four `DefaultFrameManagerGuiAcceptanceTest` methods passed |
| A2 | The reconversion probe closes the IME, then observes a composition or the unsupported message | Pass | targeted run 47371804368: `robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes` passed |
| A3 | An IME that accepts the request and then shows nothing reports the unsupported message and keeps the text | Pass | settle window in `WindowsImeReconversion`; the three `EditorSelectionBehaviorTest` cases passed |
| A4 | Both classes pass together | Pass | local `guiTest` 2026-12-04: 5/5 and 4/4 |
| A5 | Full GUI suite on the branch no longer fails these two tests | Pending | full run 47372565349 |
| A6 | PR `build` and `GUI acceptance` | Pending | PR #1829 |

## Current slice

**Implemented:** hover-verified title-button clicks, a closed-IME probe with
state diagnostics, the settle window that reports an accepted-but-invisible
reconversion, and a retry for the lazily registered Japanese input method.

**Then:** record the full-suite result of run 47372565349 and close the PR
checklist.

## Remaining blockers

- Full-suite evidence for both classes (run 47372565349).

## Latest evidence

- Full run 47347321562 (`a33d900c2`): frame test passed; IME failed with
  `japaneseIme=true; compositionEnabled=true; editing=true; status='準備完了'`.
- Full run 47360023540 (`bedeee155`): frame tests passed; the IME probe still
  failed. The failure screenshot showed the cell unchanged (`東京`), the IME on
  and no status message, so the request had been accepted and then silently
  dropped: the first composition event had already stopped the timeout.
- Targeted run 47371804368 (`1c56e9866`): the IME probe passed;
  `robotTypesANewJapaneseTaskNameAndSurvivesMpoReload` failed on the cold runner
  because the first `selectInputMethod(Locale.JAPANESE)` reported no Japanese
  input method, which the retry now absorbs.
- Full run 47360023540 also failed `TaskDateDependencyGuiAcceptanceTest` and
  `YearlessDateEntryFullWindowGuiAcceptanceTest` on FNLT/FNET expectations.
  Those belong to #1824 / PR #1825 and are out of scope here.
- `./gradlew.bat :microproject_ui:test --tests "...EditorSelectionBehaviorTest"` → BUILD SUCCESSFUL.
- `./gradlew.bat :microproject_ui:guiTest --tests "...CanonicalProjectWindowGuiAcceptanceTest"` → BUILD SUCCESSFUL, 5/5.
