# Issue #1901 — custom field definitions are not persisted

State: OPEN (design decision recorded, owner approval needed)
Issue: https://github.com/tetsuji16/microProject/issues/1901
Contract frozen at: 2026-12-05 (issue body)
Baseline HEAD: `6e10eaf4e`
Baseline working tree: clean apart from pre-existing `worktrees/*` submodule notices

## Goal and scope

Decide which custom-field definitions (alias, value list, formula, graphical
indicator) belong in the project file, their mapping per format, and how the
ValueGUID import failure is handled. File ordered child issues.

Out of scope: code changes in this issue; assignment custom fields (#1900).
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Definition scope and per-format mapping decided | pass | issue comment |
| A2 | ValueGUID import failure decided (with issue) | pass | issue comment |
| A3 | Ordered implementation child issues | pass | child issue list, see comment |

## Finding

- `Field.alias` exists (`Field` L189, `getAlias`/`setAlias` L2414-2419) and the
  alias map is captured by `Project.createWorkspace` (`fieldAliasMap`) and
  restored by `restoreWorkspace`; `Project.writeObject` (L2293-2296) puts that
  workspace into the serialized `Project`. So aliases already travel with the
  native MPO/SER payload; the MSPDI side drops them because the MSPDI exporter
  does not write ExtendedAttribute definitions.
- Lookups live only in the user preferences node
  (`CustomFieldsDialogBox` L58 `Preferences.userNodeForPackage(...).node("lookups")`),
  outside the file, so they never travel.
- MSPDI import fails closed on any `ValueGUID` (`MpxCustomFieldsConverter` L139-141)
  and on unsupported FieldIDs; the rationale is in the L60-66 comment.

## Decision

Persist **alias** and **value list** per field in the sidecar/MPO payload as
definition metadata keyed by FieldID (a missing entry means "as shipped"),
write them back as MSPDI ExtendedAttribute definitions, and treat formulas and
graphical indicators as out of scope until a formula/indicator model exists.
Handle ValueGUID separately and first: skip it with a warning instead of
failing the whole import.

## Current slice

**Next slice:** owner approves; child issue 1 (ValueGUID) is already a small,
independent change and can be filed first.
**Done when:** decision recorded in the issue.
**Then:** close this design issue once the children exist.
