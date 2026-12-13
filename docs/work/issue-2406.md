# Issue #2406 work packet

- Issue: https://github.com/tetsuji16/microProject/issues/2406
- Branch: `issue/2406-shaped-actual-reload`
- Contract baseline: `e7cefcfea753cd292100261dd210e3ea25d1a194`
- Current state: implementation, issue-specific verification, and exact-candidate PR checks complete; PR #2440 is ready for merge after the final checklist run.

## Acceptance

| Criterion | State | Evidence |
|---|---|---|
| Fractional allocation and standard contour retain Work/Duration over repeated MPO reloads; unsupported values are not silently rewritten | pass | Code SHA `4f4fb0c51`; full `:microproject_exchange:test`, plus legacy missing-Stop and two-generation reload checks; this code is unchanged at integrated SHA `0dd4c70a4` |
| Build and Windows GUI acceptance pass | pass | Integrated SHA `0dd4c70a4`: [Build](https://github.com/tetsuji16/microProject/actions/runs/49129225959) passed on ubuntu/windows/macOS; [Windows GUI acceptance](https://github.com/tetsuji16/microProject/actions/runs/49129225953) passed |

## Implementation

- Export Start/Finish/Stop for started native MPO assignments with standard shaped fixed-work contours; refuse unrepresentable Stop tuples.
- Restore native standard assignment actual prefixes after contour/bounds are final; support older MPO snapshots without Stop by deterministically deriving it and validating stored Work/Actual/Remaining independently.
- Focused regression cases: 33%/37%, Back-loaded/Bell, 1h/8h actual, repeated reloads, unchanged archive bytes on open, legacy no-Stop input.
- 6.2 Sol recommended preserving ordinary ActualWork as cumulative Work at Stop, restoring contour/bounds before Stop, and validating fields independently.

## Latest evidence

- `.\gradlew.bat :microproject_exchange:test --console=plain`: passed, 1,069 tests, 0 failures/errors, 7 skipped.
- `.\gradlew.bat :microproject_exchange:test --tests "*AssignmentWorkPrecisionRoundTripTest" --console=plain`: passed, 52 tests.
- `py -3 scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json`: passed, exit 0 on SHA `4f4fb0c51`.
- `git diff --check`: passed.
- Local `build` and GUI smoke failed at `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite` and `TwoDocumentShortcutIsolationGuiAcceptanceTest.physicalCtrlDeleteAndUndoStayWithEachActiveDocument`; each exact failure reproduced on unmodified starting SHA `e7cefcfea`. Remote checks for integrated SHA `0dd4c70a4` passed.
- Baseline GUI screenshot: `C:\tmp\microproject-2406-baseline\modules\microproject_ui\build\reports\guiTest-artifacts\TwoDocumentShortcutIsolationGuiAcceptanceTest-physicalCtrlDeleteAndUndoStayWithEachActiveDocument__.failure.png`.

**Next slice:** confirm the final PR checklist, then merge PR #2440; required Build, Windows GUI acceptance, and issue-specific evidence are complete.
