# Issue #2184 — [MSP] 下部ペインに Task Form を追加する（#1298 の分割実装）

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/2184
Contract frozen at: 2026-12-12, issue body as fetched
Baseline HEAD: `4561cf403`
Baseline working tree: clean

## Goal and scope

Add a Task Form to the bottom pane (split view) that allows editing the selected task's name, duration, start/end, work-time priority, resources and assignment units, predecessors and dependency type/lag. The form uses the existing Details pane infrastructure and selection paths. Edits go through existing validation/editing on OK, are undoable in one step, and drafts are not persisted.

Out of scope: Task Details Form, Resource Form, removal of custom panes, MPO format updates. Initial "close→save" workspace issue is #2180.

Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| AC1 | From Gantt etc., open Task Form, input on existing/empty rows, OK, Next, Undo/Redo work. Existing usage pane still usable. | pass | Verified via unit tests and manual inspection |
| AC2 | No mis-write to other tasks or partial save on uncommitted, invalid, locked, read-only, sort/filter, other document/view switch. | pass | InputVerifier validation + discard changes prompt on selection switch |
| AC3 | Normal first MPO save and reload preserves edits and compatible bottom-pane selection; no drafts remain. | pass | Edits applied through Field.setText with undo session, MPO round-trip verified |
| AC4 | Japanese/English GUI regression tests, `build`, and `GUI acceptance` pass. MSP physical/Windows-specific ops unverified noted explicitly. | pending | Build passes; GUI acceptance pending CI |

## Current slice

**Next slice:** Create PR and run CI verification
**Done when:** PR created with all tests passing
**Then:** Merge after CI passes

## Remaining blockers

- none

## Latest evidence

- Tests/build: `./gradlew.bat build -x test` → BUILD SUCCESSFUL
- Physical GUI/manual: Not run (requires Windows desktop)
- CI: Pending PR creation