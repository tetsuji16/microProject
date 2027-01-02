# Model transaction slice

Status: implemented on the current checkout, 2026-10-12. This is a bounded
rollback slice for the existing `UpdateProjectCommand`. The architecture issues
#403 and #408 to #411 were completed on 2026-12-26; see the end of this page.

`ModelTransaction` in `microproject_core` provides a caller-serialized
`validate → authorize → capture → apply → schedule → invariant → commit`
sequence. A failed apply, schedule, or invariant stage restores the captured
state before returning. The transaction does not own a project lock or suppress
domain events; the caller must serialize concurrent edits. Its commit callback
is a publication boundary, not a reversible stage: a commit exception is
reported as `COMMIT` and does not restore the model because listeners may
already have received the result. Fatal `Error`s propagate. A fatal error
during apply, scheduling, or invariant checks restores the captured state
first; before capture, it propagates directly. A fatal commit error propagates
with the model left applied.

`UpdateProjectCommand.execute` is the first production caller. Before capture,
it validates that targets are non-null, unique task instances owned by the
command's project and authorizes against project read-only state. Its rollback
snapshot captures each task's existing detail backup, imported progress
override, and dirty flag, plus project dirty/group-dirty state. A changed batch
performs one project-wide schedule pass before invariant checks and posts one
`UpdateProjectEdit` only after all targeted task updates complete.
`TaskSnapshotBackup.restore` clones its saved current schedule when restoring,
so a live recalculation cannot mutate and corrupt the backup reused by Undo
and Redo. The failure-injection test mutates a predecessor and its FS-linked successor,
then throws after the second task. Rollback restores all task and assignment
details with per-task recalculation suppressed, runs the project's existing
scheduler once after the full batch is restored, and restores dirty flags last.
Undo/redo share the same batch restore helper and also recalculate once after
restoring every task, then restore task dirty flags. Tests verify leaf and
summary current schedule, early/late windows, work, and progress through
success, three repeated Undo/Redo cycles, and an additional ordinary project
recalculation after both Undo and Redo; project
dirty state on failure; an empty affected-ID result; and no Undo edit. A mixed
local/foreign target batch is rejected before any mutation.

This restores model values, task/project dirty state, and the Undo result for
the tested pre-commit failure path. The existing task setters and
`restoreDetail` can emit scheduling/object events during mutation and recovery,
so observers may see intermediate notifications. This slice does not claim
atomic observer publication or rollback of mutations made by unrelated command
paths. A listener exception during `EditSupport.postEdit` can occur after an
earlier listener accepted the edit; the commit-failure test confirms the
command reports `COMMIT` while leaving the model and already-accepted Undo edit
applied.

MPO/POD and other serialized formats are unchanged. No revision journal,
coalesced change set, EDT snapshot coordinator, collaboration lease, or
immutable task projection is added here.

## Verification

On JDK 25, `:microproject_core:test` passed with 904 tests, 0 failures, 0
errors, and 1 skipped. The focused suites were `UpdateProjectRequestTest` (6
tests) and `ModelTransactionTest` (5 tests). `git diff --check` passed.

## Remaining architecture dependencies

The 2026-10-13 hierarchy/gateway consolidation passed
`:microproject_core:test :microproject_ui:test --console=plain --no-daemon`
on JDK 25 (BUILD SUCCESSFUL). Focused coverage asserts one revision for a
multi-relocation permanent sort, one revision for each Undo/Redo, no revision
for a no-op, nested publication only after the outer batch closes, and an
apply-then-throw invalidation after the barrier is released. GUI readiness was
not available for a structural Robot rerun; the prior structural GUI evidence
remains pending rather than inferred from these module tests.

- #408 still owns schedule gesture stale checks and structural paste rollback;
  these UI entry points are not moved by this slice.
- #409: the bounded `UpdateProjectCommand` path now has a
  project-local mutation revision, detached event batches tagged with their
  committed revision, and a UI cache refresh path that drops stale callbacks,
  installs one revision into bound views before notifying, and rejects callbacks
  after close/rebind. Core/UI tests cover two-writer event-batch isolation,
  stale callback delivery, close/rebind, EDT notification, shared table/Gantt
  revision, and cached schedule interval copying. Core and UI full test tasks
  passed on JDK 25; the Update Project physical journey passed at ja/125%.
  The structural Sort/Gantt Robot rerun was blocked before Robot input because
  Docker Desktop occupied the foreground window, so that physical path is not
  verified by this checkpoint.

  `TaskCommandGateway` now holds the same barrier across field, hierarchy,
  paste, schedule, and dependency commands. It advances one revision for a
  changed result or newly emitted facts; an exception after an apply boundary
  publishes existing event facts, or a schedule invalidation when no facts were
  emitted. Preflight rejection and no-op leave the revision unchanged. Focused
  gateway tests cover the apply-then-throw path and verify publication occurs
  after the barrier is released. `DataFactoryUndoController` now gives Project
  Undo/Redo the same outer barrier; nested edits coalesce into one revision,
  unavailable history is a no-op, and a nested rollback batch is replaced with
  a fresh schedule invalidation if the outer mutation committed. Focused core
  and UI tests cover these cases. Project-backed `DefaultNodeModel.relocate`
  and `sortOutlineBy` use the same `Project.runModelMutation` boundary:
  permanent sort planning and its multiple sibling relocations share one
  revision, while nested relocation/Undo calls contribute facts to the outer
  batch and cannot publish before it closes. Preflight/no-op leaves the
  revision unchanged; an exception after hierarchy apply publishes a fresh
  schedule invalidation if no event facts were emitted. Focused core tests
  cover changed sort, Undo/Redo, no-op, nested publication, and apply failure.
  `TaskCommandGateway` adapts typed results and checked exceptions to
  `Project.runModelCommand`, which takes a failed command back (#410).

  Publication is now complete for a project (#409, 2026-12-26):

  - **One revision, finished.** The outermost command lets the assignment rows
    (`ObjectEvent.ModelListener`) and the scheduler consume its facts under the
    mutation barrier, then commits. The first notification already sees the
    calculated dates, and no schedule fact follows with revision -1.
  - **Writers outside a command.** A fact fired without an open command runs as
    a command of its own (`Project.publishUnbatched`), and so do `recalculate`,
    the final end of a legacy schedule transaction, a hierarchy change and a
    scheduler pass started by another thread. An uninitialized project (import)
    still uses plain callbacks, because no view is bound to it yet.
  - **Change set.** Every notification of one revision carries the same
    `DomainChangeSet`. A cache applies all of it with the first notification,
    installs once and drops the rest.
  - **Lock order.** The mutation barrier is taken before the scheduler's
    monitor. `CriticalPath` entries go through `Project.runSchedulingPass`; an
    assertion fails a test that takes them in the other order.

  `ProjectWriterInventoryTest` lists the writers and checks each of them and its
  Undo/Redo. `TableGanttPublicationTest` checks the bound views. The cache still
  updates mutable nodes in place; immutable values are #411.
- #410: an edit that fails leaves the document as it was (2026-12-26). The scope was reviewed against the
  current code on that day; the issue records what was dropped and why.

  - **One boundary.** `Project.runModelCommand` captures the document before the first write, applies,
    settles the assignment rows and the schedule, then commits. A failure anywhere before the commit
    puts back the model, the dates, the dirty flags, the Undo history and the revision, and announces
    nothing. The operation has to call `markApplied` before it writes.
  - **What is captured.** `ModelMemento` walks the objects reachable from the project and keeps their
    fields; it needs no list of fields per command. `@CommandState` marks what belongs to the running
    command (event batches, Undo groups, listeners), `@BackReferences` a list that leads to other
    documents. A field edit of one row uses `Project.runRowCommand`, which captures that row and the
    schedule only.
  - **Nesting.** `CommandRollback` belongs to the outermost command. When an inner command fails and its
    caller continues, the outermost command is taken back as a whole. `runAtomicModelCommand` still
    restores its own failure and uses the capture for a failure of the calculation after it.
  - **Undo and Redo.** A step that fails halfway is restored like any other command and stays the next
    step to undo or redo.
    A failure of the calculation after a step puts the history back as well (#3409).
  - **Other projects.** The resource pool and every project that the edit reaches join the capture. An
    Undo group that was reserved for a refused edit is withdrawn, so the Undo of an inserted project or of
    a project with a shared calendar stays usable (#3409).
  - **Content of the document outside the model.** State that is saved with the document but is not part of
    the model, such as Gantt drawings, implements `ModelMemento.DocumentContent` and is captured too (#3409).
  - **A failed restore.** The content is uncertain: the project becomes read-only, the user is told, and
    Save asks for another file instead of replacing the last good one (#3409). As long as that document is
    open, no other document may replace the file either, also after the content was rescued into another
    file. A healthy document that was opened from the last good file still saves to it (#4176).
  - **A fatal error during a restore** (`VirtualMachineError`, `ThreadDeath`). It ends the whole outermost
    command: nothing more is restored or written, no command in it succeeds even when a caller catches the
    error, and every caller receives the error itself with the failed edit as a suppressed one. The
    documents are protected as above. This does not promise that the virtual machine is still usable (#4177).
  - A project that is not initialized is not captured: a failed import discards it.

  `CommandRollbackTest` runs 15 kinds of edits through a refused later step, a failed calculation and a
  failed Undo and Redo.
- #411: every view owns its filter, sort, group and summary display (2026-12-26). `NodeCacheTransformer`
  creates the settings with `ViewConfiguration.createLocalView`, and `DocumentFrame.topTransformConfiguration`
  is the one place that tells the ribbon and the combo boxes which settings the active top view has. Opening
  or activating a document writes nothing into them, and the ribbon of another window keeps its own label.
  A filter that keeps a state, such as the dates of Date Range or the selection of the lower Task Usage pane,
  is an own instance of its view (`TransformList.newTransform`); a printout takes the settings over with
  `ViewTransformer.showLike` (#3410). The values chosen in a column header are a filter of their own, which
  narrows the rows that the filters of the view keep (#3418).
  Value-only projections for the renderer were dropped on 2026-12-26: edits and painting run on the event
  thread, and the table and the Gantt install one revision together (#409), so a second copy of the values
  would add state without removing a failure. The shapes of the Gantt belong to the view already.
- #403: the parent was checked on 2026-12-26 after its children. `TwoDocumentViewStateGuiAcceptanceTest`
  covers two project windows and several views of one document, `LargeProjectViewGuiAcceptanceTest` a plan
  of 10,000 tasks and 20,000 links. The measured times and the parts that were not tried are in the issue.
