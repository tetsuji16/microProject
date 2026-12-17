# Issue #2091 — Resource Usage work buckets

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2091
Contract frozen at: 2026-12-16
Baseline HEAD: `edc6da723`
Baseline working tree: separate worktree from origin/master, clean before intake.

## Goal and scope

Verify Resource Usage names, whole-row Work and time-phased Work for resources and expanded assignments. Keep existing configuration and Work model intact.

Out of scope: new defaults, scheduling changes, file formats.

## Acceptance

| ID | Required result | State | Evidence |
|---|---|---|---|
| A1 | Resource names, whole-row Work and selected timescale buckets, exact zero blank and nonzero numeric | Pass | ResourceUsageWorkBucketsTest and UsageNameAndWorkGuiAcceptanceTest |
| A2 | Explicit columns and details, Japanese and English GUI routes and saved settings restored | Pass | UsageNameAndWorkGuiAcceptanceTest, 4/4 in each language on Windows |

## Current slice

**Next slice:** Integrate the verified candidate and check the required PR checks.
**Done when:** Required checks pass on the pushed candidate.
**Then:** Close the issue when the checks pass.

## Remaining blockers

- Required PR checks are pending.
- The full UI suite has one existing font-family comparison failure. The same failure occurs on the unchanged baseline. The affected class passes in isolation.

## Latest evidence

- Focused resource bucket test passed with daily and weekly intervals.
- Windows Robot GUI passed in Japanese and English, including restored settings after zoom.
- Full UI suite with 1536m heap and worker replacement ran 2,720 tests, with one failure and six skipped. The unchanged baseline ran 2,719 tests with the same failure and six skipped.
- Initial full UI run exhausted the default JVM heap.
- CI: pending candidate push.
