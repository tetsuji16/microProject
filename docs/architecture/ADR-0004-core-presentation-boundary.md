# ADR-0004: Core presentation boundary debt

- Status: Accepted
- Date: 2026-11-30
- Decision owner: Project maintainers
- Related work: issue #737 (parent), #1674 (ledger and gate)

## Context

`microproject_core` owns the scheduling and project model. A staged migration
has removed Swing dialogs, `Alert`, desktop APIs and UI dispatch from that
module. Its production source still contains JDK presentation-adjacent types
and two packages that hold display and print settings. At master
`5a17f347d`, `docs/architecture/core-presentation-debt.txt` records 200 exact
references. Removing all of them at once would either break the Java
serialization contract of POD/MPO files and the workspace sidecar, or require
redesigning the undo and tree contracts that core and UI currently share.

The parent issue asks for the remaining references to be reduced one caller at
a time and for each reference we keep to carry a purpose and compatibility
reason. Without a recorded decision, each change has to re-litigate whether a
reference is debt or an accepted low-level type, and new UI dependencies can
re-enter core unnoticed.

## Decision

1. **No UI widgets in core.** Swing dialogs, components, `Alert`, desktop and
   reflection into `GraphicManager` must not be introduced into
   `microproject_core`. `verifyArchitectureBoundaries` rejects new references
   to `javax.swing`, `java.awt`, `com.microproject.view.configuration` and
   `com.microproject.print`; it also requires deleting ledger entries when
   their callers leave core.
2. **Headless JDK framework types stay until replaced as a group.**
   `javax.swing.undo` is the base of the core-owned undo framework
   (`UndoController`, `EditSupport`, the `*Edit` classes); `javax.swing.tree`
   and `TreeModelListener` are the base of the core node hierarchy that the
   Swing trees consume. These are not UI widgets and have no desktop
   dependency. Replacing them needs a core contract and a UI adapter with
   undo/redo and event-order tests, so they are not changed piecemeal.
3. **Persisted values stay with their format contract.** `Project` and
   `Dictionary` serialize `GanttBarFormatOverrides`, `SpreadSheetFieldArray`,
   `BarStyles`, `CellStyles` and related types into project files.
   `Project.Workspace` stores `PrintSettings` in the Java-serialized workspace
   sidecar. `java.awt.Color`, `Font`, `PageFormat` and `Paper` are value types
   inside those payloads. Moving the packages or renaming those fields needs a
   `ClassRelocations` entry and a POD/MPO and workspace save/reload proof in
   the same change; no such move is made without that evidence.
4. **Compatibility allowlists stay narrow.** The `java.awt` and `javax.swing`
   entries in `SafeObjectInput` exist so older POD files can still be read.
   Adding an entry requires a legacy fixture that needs it.
5. **The ledger is the record.** Every section of
   `docs/architecture/core-presentation-debt.txt` starts with a `# reason:`
   line naming the purpose and the compatibility constraint. The build reads
   only entries that follow such a line and fails on an undocumented entry.
   An entry is removed when its last caller leaves core, never by deleting the
   reason line while keeping the entry.

## Consequences

- The remaining debt is explicit and reviewed at each boundary change instead
  of being an unbounded list of imports.
- Undo and tree migration is a single coordinated change across core and UI,
  not a per-file substitution.
- Graphic and print settings keep their persisted class names until a tested
  relocation path exists; a display-only caller may move before its stored
  value type does.
- Removing an unused presentation type from core is allowed and removes its
  ledger entry in the same change.

## Verification

```powershell
.\gradlew.bat verifyArchitectureBoundaries verifyArchitectureBoundaryFixtures --console=plain
```
