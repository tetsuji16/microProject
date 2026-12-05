# Issue #1856 — DateTime.gmt / fromGmt are identity mappings

State: OPEN (investigation complete, awaiting owner decision)
Issue: https://github.com/tetsuji16/microProject/issues/1856
Contract frozen at: 2026-12-05 (issue body)
Baseline HEAD: `6e10eaf4e`
Baseline working tree: clean apart from pre-existing `worktrees/*` submodule notices

## Goal and scope

Confirm that `gmt()` / `fromGmt()` / `gmtDate()` cannot convert zones, classify
every caller's Date assumption, and decide fix vs removal.

Out of scope: code changes in this issue; revisiting ADR-0003.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Caller Date assumption (local vs GMT) recorded | pass | issue comment |
| A2 | Fix/remove decision with rationale recorded | pass | issue comment |
| A3 | Child issue exists when implementation is needed | pass | child issue filed, see comment |

## Finding

`calendarInstance()` (L45-49) pins GMT, so
`calendarInstance().getTimeZone().getOffset(t)` is always `0`; the conversion
reduces to `t - 0` / `t + 0`. Re-ran the arithmetic under a JST default zone:
offset reported 540 minutes from the local zone, yet `gmt(d) == d` and
`fromGmt(d).equals(d)` both held. The status quo is therefore the ADR-0003
GMT-read convention, not a broken conversion.

No code ever calls `setGmtConvertion(...)` (`git grep -nE "setGmtConvertion|isGmtConvertion" -- modules`),
and no test covers these helpers, so the toggle is already unreachable.

Callers: the UI date fields use `EditOption.getDateFormat()` /
`getShortDateFormat()`, which are GMT formatters, so the `Date` they hand back
is already GMT-read. `TimesheetEntryPane` pairs `getCachedStart()` (fromGmt)
with `getCachedEnd()` (gmt), which is inconsistent relative to
`Assignment.getCachedStart/End` (plain `Date`) and undetected precisely
because both sides are identity. `ProjectDialog` L329 computes `zz` and never
uses it.

## Decision

Do not restore local-zone conversion (that would break ADR-0003 and change
persisted values). Remove the dead toggle and the conversion arithmetic, keep
the method names as documented identity/no-op helpers (or deprecate them) so
call sites shrink without a wire change; then remove the unused `zz` local and
make the timesheet accessor consistent. This is a small, behavior-preserving
patch; the owner's approval is needed because it touches a public helper.

## Current slice

**Next slice:** owner approves the child issue; implementation follows there.
**Done when:** decision recorded.
**Then:** close this investigation issue.
