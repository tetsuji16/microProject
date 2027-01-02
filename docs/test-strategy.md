# Test strategy

## Why this exists

Machine time is not the bottleneck: the unit suite (about 3,100 tests) runs in
about two and a half minutes, and the GUI smoke suite in about seven minutes on
CI. The cost is in how work is verified. Agents and contributors were writing
one physical Robot journey per command family, running the full `guiTest`
(45+ minutes) and the ja/en × 100/125/150% matrix for ordinary changes, and
waiting on Windows CI before they could finish. Most of those Robot tests
check the model, Undo/Redo, and MPO reload, which a headless test observes
just as well, in milliseconds, on every OS.

This document sets the rule: **test each contract at the lowest layer that can
observe it.** It refines [GUI quality gate](gui-quality-gate.md); where the
two disagree on which layer or which run is required, this document wins.

## Selecting a verification scope

Read the owning [module contract](architecture/contracts/) and the input and output in the issue.
Run `python scripts/affected.py` to inspect the command, then add `--run` to execute it.
Use `--base HEAD` for worktree changes alone. The default compares with origin/master.
Use `--modules` to include every test in affected modules and their consumers.
For a change to a shared API, service registration, reflection or runtime lookup,
include the relevant consumer examples explicitly and request a full PR run with
`<!-- full-unit-suite -->` in its body.

| Trigger | Unit coverage |
|---|---|
| Recognized feature | Explicit contract examples and feature patterns, including matching regression tests |
| Other Java production changes | Owning package and packages of transitive users identified by Java names. Unmatched modules run in full |
| Unclassified files or unavailable history | Full unit suite |
| Pull request | Selected plan plus mandatory examples from all eight modules. Both Windows and Linux build and check XML evidence |
| Master push | Full unit suite and comparison against the inferred plan |
| Nightly at 02:35 JST | Full Linux, Windows and macOS unit builds |
| Release | Full release build and existing release gates |

The Java index follows names in source files. It can include unrelated classes with the
same name and cannot establish runtime reachability. An out-of-plan failure on master
is a prompt to reproduce and widen the corresponding rule. Check the failing test
against the base before attributing it to the change. Cumulative XML time excludes
compilation, parallel scheduling and runner startup. A green selected run alone
does not measure time saved or prove complete coverage.

## Shared values and compiled references

Run `bash gradlew :microproject_contracts:test` for immutable values. The input
generator uses a recorded seed. Contract tests check identity, copies and
invalid boundaries. The new module compiles against java.base and imports
no production libraries. The core API exposes its values to existing consumers.

For narrowed runs, `scripts/affected.py` compiles affected test classes first.
JDK jdeps traces class references back to additional test packages. This can
only expand the source plan. Preview uses existing compiled classes when available.
Unknown analysis errors select all tests. Resources, reflective lookups and
inline constants still need the source rules and full regression runs.

On Linux, run `bash gradlew :microproject_contracts:jacocoTestReport :microproject_contracts:mutationTest`.
Nightly builds and changes to the module or dependency verification publish both reports.
PIT targets the drawing and command result using deterministic Jupiter tests.
Inspect surviving mutants in the HTML report and add assertions for observable behavior.
A surviving mutation may also be behaviorally equivalent. The coverage report includes
the jqwik properties and the architecture check. Keep all these tools off the product classpath.

## Layers

| Layer | Where | Runs | What belongs here |
|---|---|---|---|
| L1 model | `src/test` in core, application, exchange | Windows and Linux on PRs, plus macOS on pushes to master | Scheduling, calendars, hierarchy, file read/write, Undo of model edits. |
| L2 headless UI | `microproject_ui/src/test` (`java.awt.headless=true`) | Windows and Linux on PRs, plus macOS on pushes to master | Command route: dispatch a `CommandId` on a real document with `HeadlessDocumentFixture` (example: `HeadlessDocumentCommandTest`), then check the model, rejection result, Undo/Redo, and MPO reload. Enablement and selection rules. Dialog content-panel layout with the container-based `DialogLayoutAssertions` checks. Renderers and table models. |
| L3 physical journey | `microproject_ui/src/guiTest`, tagged `@GuiJourney` | every PR (Windows) | One Robot test per **input mechanism** (below), proving that a real click, key, or drag reaches the canonical command and that the result is visible. Not one per command. |
| L4 visual audit | full `guiTest` and the locale × scale matrix | weekly schedule, stable release, or shared layout changes | Screenshots, clipping at 125/150%, English layout, window shell. |

A command that is reachable from the ribbon, a menu, a context menu, and a
shortcut shares one canonical command object (gate rule "one command
pipeline"). Its behavior is tested once at L2. Each input mechanism is tested
once at L3. Do not multiply the two.

## Language coverage

Run the client dictionary check from the repository root with JDK 25. It needs
no Gradle dependencies or desktop. The build runs it immediately after JDK setup.

```sh
java -cp modules/microproject_core/src/main/resources modules/microproject_core/src/test/java/com/microproject/i18n/ClientTranslationCheck.java
```

The client, menu, usability and load-warning tests read the same language list
as the language selector from configuration.xml. English supplies the base
messages. Taiwan has full dictionaries. Mainland Chinese client overrides may
omit inherited keys but must preserve arguments on the keys they supply.

Keep command logic independent of translated labels. Use stable command IDs
and message keys, format text at the display boundary, and let Swing size
controls from their preferred sizes. Exercise behavior once per command and
check every configured dictionary without launching a desktop for each one.
Keep the required release GUI matrix. Add focused visual checks for the risk
that changed, such as long German labels, Arabic right-to-left layout or
Tamil glyph shaping. Dictionary checks cannot establish readability or meaning.

## Input-mechanism journeys

`-PguiTestSuite=journeys` runs exactly the tests annotated with
`com.microproject.testsupport.GuiJourney`. There is one per mechanism:

| Mechanism | Journey |
|---|---|
| `RIBBON_CLICK` | `TaskInformationRibbonGuiAcceptanceTest.linkAndUnlinkSelectedTasksThroughRibbonRoundTripsDependency` |
| `KEYBOARD_SHORTCUT` | `TwoDocumentShortcutIsolationGuiAcceptanceTest.physicalCtrlDeleteAndUndoStayWithEachActiveDocument` |
| `CONTEXT_HELP` | `RibbonCtrlF1GuiAcceptanceTest.physicalCtrlF1FromTaskCellDoesNotOpenContextHelp` |
| `TITLE_SEARCH` | `TaskPercentProgressGuiAcceptanceTest.quickAccessHistoryDistinguishesMenuFromSingleStep` |
| `DIALOG_KEYS` | `FlatUiSupportDialogBindingsGuiAcceptanceTest.enterActivatesTheDefaultButtonOnceAndEscapeDisposesTheDialog` |
| `CELL_EDIT` | `U26SpreadsheetInputTransactionGuiAcceptanceTest.robotTypesDurationAndPercentAsOneInputTransaction` |
| `CELL_NAVIGATION` | `WrapTextFocusGuiAcceptanceTest.nameTailAndGanttHitStayVisibleAcrossMouseAndKeyboardSelection` |
| `GANTT_DRAG` | `GanttBarDateDragGuiAcceptanceTest.robotDragBetweenBarsCreatesDependencyAndUndoRestoresModel` |
| `TASK_ROW_DRAG` | `TaskInformationRibbonGuiAcceptanceTest.physicalTaskRowHeaderDragReordersStableTasksAndSurvivesUndoAndReload` |
| `GANTT_WHEEL` | `TaskTableGanttGridGuiAcceptanceTest.physicalGanttWheelModifiersHaveOneScrollOwnerAndOneStep` |
| `TASK_ROW_CLICK` | `TaskInformationRibbonGuiAcceptanceTest.physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors` |
| `CONTEXT_MENU` | `TaskInformationRibbonGuiAcceptanceTest.robotTaskPopupInsertAddsSelectedRowCountAboveSelectionAndOneUndoRevertsBatch` |
| `HEADER_CLICK` | `ResourceHeaderSortingGuiAcceptanceTest.physicalHeaderClickSortsAndTogglesWithoutMutatingResources` |
| `HEADER_DOUBLE_CLICK` | `TaskTableGanttGridGuiAcceptanceTest.doubleClickingTheNameColumnBoundaryFitsTheColumnToItsContent` |
| `DIALOG` | `ChangeWorkingTimeDialogGuiAcceptanceTest.robotOpensWorkingTimeDialogAndCancelsWithoutCommit` |
| `DIALOG_ROW_JUMP` | `ResourceLevelingDialogGuiAcceptanceTest.keyboardJumpsFromAnUnresolvedRowToTheResourceSheet` |
| `FILE_CHOOSER` | `RibbonExternalCommandGuiAcceptanceTest.robotEscapeAndCancelCloseTheFileOpenChooserWithoutOpeningAProject` |
| `WINDOW_SHELL` | `ApplicationCloseGuiAcceptanceTest.closingTheApplicationWindowLeavesOnlyTheProjectFile` |

Gradle checks during configuration that every declared `InputMechanism` is
annotated on exactly one test. The `smoke` name remains for workflow and release
defaults, and selects the same tagged journeys as `journeys`.

## What to run for a change

| Change | Required tests | Not required |
|---|---|---|
| Refactor with no behavior change | Compile and the owning module's `test` | Any `guiTest` |
| Model or command behavior | L1/L2 test of the canonical command: before/after state, rejection, Undo/Redo; MPO reload when project data changes | A new Robot test |
| New or changed physical route (new button, shortcut, drag, menu) | L2 route test that the route reaches the command; the journey for that mechanism, through CI | A Robot test per command on that route |
| Dialog layout | L2 content-panel layout assertion; CI journeys | The visual matrix, unless shared layout code changed |
| Shared layout, theme, scaling, or window shell | L2 assertions; `visual` or `full` CI dispatch | — |
| Release | `full` and the visual matrix (release workflow) | — |

For scheduling behavior, the fixture must represent every input state that
selects a different production path. In particular, distinguish auto/manual
tasks and real assignments/no assignments; add links when the contract concerns
dependent dates. A test of an unassigned task does not stand in for a task with
real assignments, even when both use the same task-table field. Assert the
committed model dates and rendered values, and use a fixed calendar/dependency
oracle rather than deriving the expected result from the same scheduling call
under test. For Gantt changes, assert that the physical gesture selected the
intended bar and committed a date change before checking dependency resolution.

For dependency regressions, record a compact coverage matrix in the issue or
PR. Record the edited endpoint and whether the operation targets the
predecessor or successor. Include FS, SS, FF and SF at L1 with zero lag, a lead
and a positive lag. Exercise each affected production path with the calendar,
constraint, scheduling mode, actuals and assignment states that change its
outcome. Cover the binding link when multiple predecessors compete. Use
independent fixture dates or endpoint inequalities from the documented rule.

At L2, cover each changed task-table or Gantt command route and verify
its model and rendered projection. Use the existing physical journeys to cover
keyboard commit and bar drag. In a physical route test, verify the outcome as
published by the user action. Calling the action directly, injecting the editor
value, or recalculating the project proves a narrower contract. Make that
boundary explicit in the evidence. For mutations, check one Undo and one Redo,
then compare linked tasks and dates after reopening the saved project.

Rules for agents and contributors:

- Do not run the full `guiTest` locally for an ordinary change. CI runs the
  journeys on every PR; the full suite runs on schedule and for releases.
- PR evidence is the test names you added or changed, the commands you ran
  with their result, and the CI run link. Screenshots are needed only for
  visual changes.
- A new Robot test needs a reason that no L2 test can give: a new input
  mechanism, or a defect that only reproduces through real OS input or focus.
  Write that reason in the test's Javadoc.
- A GUI bug still needs a regression test that fails before the fix. Put it at
  the lowest layer that reproduces the defect.
- Run related tests serially. Do not start a second Gradle test or GUI run until
  the first process exits; concurrent GUI runs share one desktop and can make
  input evidence ambiguous. A focused pass is only local evidence: after it,
  run the owning test class and module before treating the change as verified.

## Migration

The existing suite predates this rule. Work through these issues, tracked
under #773:

1. #1027 (done): switch `smoke` to the journey tag and remove the
   hand-maintained list.
2. #1028: move dialog-layout checks to L2, and move unit-level classes out of
   `guiTest`.
3. #1034: replace command-behavior Robot tests with L2 tests that use
   `HeadlessDocumentFixture`.
4. #1025: remove dependence on the run date.

Until each is done, keep the existing tests passing; do not delete a Robot
test before its L2 replacement is merged.
