# Issue #1860 — DateTime.MAX_CALENDAR is 2049-12-31, not 2050-01-01

State: OPEN (investigation complete, awaiting owner decision)
Issue: https://github.com/tetsuji16/microProject/issues/1860
Contract frozen at: 2026-12-05 (issue body)
Baseline HEAD: `6e10eaf4e`
Baseline working tree: clean apart from pre-existing `worktrees/*` submodule notices

## Goal and scope

Confirm the literal value of `Holder.MAX_CALENDAR`, classify every
`getMaxDate()` / `getMaxCalendar()` caller by whether it assumes 2050-01-01,
and record a fix/no-fix recommendation.

Out of scope: code changes in this issue; revisiting the 2050 upper bound.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Caller-by-caller assumption is recorded | pass | issue comment |
| A2 | Fix / no-fix decision with rationale is recorded | pass | issue comment |
| A3 | Child issue exists when the decision is to fix | pass | child issue filed, see comment |

## Finding

Verified by running the same lenient `Calendar` construction
(`2050, JANUARY, 0`): the value is `2049-12-31T00:00:00Z`, and
`midnightNextDay(MAX) - 1` is `2049-12-31T23:59:59.999Z`.

Callers (`git grep -nE "getMaxDate\(\)" -- modules`):

- `SpecialDateFormat` L67/L79 — the value is a sentinel for "No End" and is
  parsed back to the same constant, so the exact date is irrelevant.
- `Project.validatePersistedStatusDate` L781 — already compensates with
  `midnightNextDay(...) - 1`, i.e. a last-supported instant, not a day start.
- `EarnedValueCalculator.defaultEnd`, `FieldContext.defaultEnd`,
  `ValueObjectForInterval.end`, `ScheduleInterval.maximumStart/maximumEnd`,
  `MpxResourceAvailabilityConverter.DOMAIN_END`, `MPXConverter` L307 —
  inclusive-ish open-ended upper bounds; one day of extra window is harmless
  for a bound, one day less is invisible below 2049.
- `Availability.setAvailableTo` L71 and `ValueObjectForIntervalTable.getStart`
  L120 — used as a `Math.min` seed, so the value never becomes user data.
- `RangeIntervalGenerator.continuous()` — its own comment says 1/1/3000 while
  it uses this value; the comment is already inconsistent with the code
  independently of the off-by-one.

Only `EarnedValueCalculator` passes the bound into `isInRange`
(`Assignment.isInRange` L544: `finish > s && start < taskEnd`), so work that
starts exactly at the bound is excluded. That is a strict-upper-bound
semantics issue, not a consequence of 2049-12-31 versus 2050-01-01.

## Decision

Fix as a two-line, no-wire-format change, because the constant contradicts its
own name and one comment in the same file; but keep the observable range
identical by making the bound the **first instant outside** the range. Then
every "exclusive upper bound" caller stays correct, `validatePersistedStatusDate`
keeps its meaning, and `SpecialDateFormat`/sentinel callers are unaffected.

## Current slice

**Next slice:** owner approves the child issue; implementation follows there.
**Done when:** decision recorded in the issue.
**Then:** close this investigation issue.
