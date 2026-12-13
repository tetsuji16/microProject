# Issue #2406 work packet

- Issue: https://github.com/tetsuji16/microProject/issues/2406
- Branch: `issue/2406-shaped-actual-reload`
- Contract baseline: `e7cefcfea753cd292100261dd210e3ea25d1a194`
- Current state: implementation and MPO persistence regressions complete; the two unrelated local gate failures reproduce on the unmodified starting SHA.

## Acceptance

| Criterion | State | Evidence |
|---|---|---|
| Fractional allocation and standard contour retain Work/Duration over repeated MPO reloads; unsupported values are not silently rewritten | pass | `AssignmentWorkPrecisionRoundTripTest`, full `:microproject_exchange:test`; legacy missing-Stop fixture and two-generation reload checks |
| Build and Windows GUI acceptance pass | blocked locally | Full `build` fails unrelated `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite`; GUI smoke and focused rerun fail unrelated `TwoDocumentShortcutIsolationGuiAcceptanceTest.physicalCtrlDeleteAndUndoStayWithEachActiveDocument` |

## Implementation

- Export Start/Finish/Stop for started native MPO assignments with standard shaped fixed-work contours; refuse unrepresentable Stop tuples.
- Restore native standard assignment actual prefixes after contour/bounds are final; support older MPO snapshots without Stop by deterministically deriving it and validating stored Work/Actual/Remaining independently.
- Focused regression cases: 33%/37%, Back-loaded/Bell, 1h/8h actual, repeated reloads, unchanged archive bytes on open, legacy no-Stop input.
- 6.2 Sol recommended preserving ordinary ActualWork as cumulative Work at Stop, restoring contour/bounds before Stop, and validating fields independently.

## Latest evidence

- `.\gradlew.bat :microproject_exchange:test --console=plain`: passed, 1,069 tests, 0 failures/errors, 7 skipped.
- `.\gradlew.bat :microproject_exchange:test --tests "*AssignmentWorkPrecisionRoundTripTest" --console=plain`: passed, 52 tests.
- `py -3 scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json`: passed, exit 0.
- `git diff --check`: passed.
- `.\gradlew.bat build --console=plain`: failed at `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite`; the focused test failed on both candidate and unmodified `e7cefcfea`.
- `.\.github\scripts\run-gui-acceptance.ps1 -Suite smoke`: failed at `TwoDocumentShortcutIsolationGuiAcceptanceTest.physicalCtrlDeleteAndUndoStayWithEachActiveDocument`; the focused test failed on both candidate and unmodified `e7cefcfea`, with no foreign foreground overlap. The diff does not touch GUI or core sources.
- Baseline GUI screenshot: `C:\tmp\microproject-2406-baseline\modules\microproject_ui\build\reports\guiTest-artifacts\TwoDocumentShortcutIsolationGuiAcceptanceTest-physicalCtrlDeleteAndUndoStayWithEachActiveDocument__.failure.png`.

**Next slice:** commit the implementation and open a `Refs #2406` PR with the unmet broad-gate criterion documented; then collect exact-candidate required checks and review. Do not merge or close until every original criterion has passing evidence.
