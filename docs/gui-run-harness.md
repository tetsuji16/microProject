# GUI run harness

Every `guiTest` test is recorded by `GuiRunRecorder` (a JUnit 5 extension registered in
`src/guiTest/resources/META-INF/services/org.junit.jupiter.api.extension.Extension`). The record is
written to files only and does not change a test's result unless `microproject.gui.failOnUncaught`
is `true`. Files go under `<microproject.gui.artifacts.dir>/runs/<class>/<test>/`
(default `modules/microproject_ui/build/reports/guiTest-artifacts`).

## Files per test

| File | Content |
|---|---|
| `events.jsonl` | One JSON object per line. Common items: `seq`, `t` (ms since the test started), `wall` (ISO-8601), `type`. |
| `summary.json` | `class`, `method`, `status` (`passed`/`failed`/`aborted`/`disabled`), `durationMillis`, `counts`, and `failure` (type, message, first 20 stack lines) for a failed test. |
| `state-<n>.json` | One per snapshot: `gantt`, `view`, `project`, `tasks`. A `final` snapshot is always taken after the test. |
| `edt-stall-<n>.txt` | All-thread dump taken when the EDT stopped answering. |
| `components-final.json` | Failed tests only: the component tree of every showing window (class, name, text, visible, enabled, screen rectangle). |

`runs/summary.json` (one row per test plus totals) and `runs/report.html` (one self-contained table,
rows with failures, `uncaught`, `log-severe`, `edt-stall` or `edt-violation` first) are written by the
`guiRunReport` task, which runs after every `guiTest`.

## Event types

- `test-start`, `test-end`: bounds of the test.
- `step`: written by `GuiRunRecorder.step(name, attributes)`. The `gantt` item holds the visible chart's
  `leftEdge`/`rightEdge` (UTC ISO-8601) and `leftEdgeMillis`/`rightEdgeMillis`, or `null` without a Gantt view.
- `snapshot`: written by `GuiRunRecorder.snapshot(label)`; `file` names the `state-<n>.json`.
- `log`: a `java.util.logging` record of `WARNING` or higher (root logger and `com.microproject.runtime`).
- `uncaught`: an exception no thread handler caught. The previous default handler is still called and restored afterwards.
- `edt-stall`: the EDT did not answer for 500 ms. One event per stall; `durationMillis` is added when it answers again.
- `edt-violation`: `RepaintManager.addInvalidComponent`/`addDirtyRegion` called outside the EDT, with the top 15 stack lines.
  A `repaint()` called directly by application code is allowed and is not recorded.

## Classifying EDT violations

The recorder keeps every violation in `events.jsonl` and `summary.json`. A `Test worker` thread name alone does not
show whether the source is a fixture or a product route. When auditing synchronous fixture setup, compare the recorder
count immediately before and after that setup, and assert that EDT-bound Swing construction and changes add no events.
The run-wide count remains intact, so violations from later Robot input, product callbacks, and rendering are still
visible. For events outside a measured setup block, inspect their stack and the test action that preceded them before
assigning ownership. Do not subtract fixture-looking events from the recorder output.

The #3809 Windows run [52683217532](https://github.com/tetsuji16/microProject/actions/runs/52683217532) recorded 198
events in `RibbonExternalCommandGuiAcceptanceTest.robotEscapeAndCancelCloseTheFileOpenChooserWithoutOpeningAProject`.
The extended local trace ended at `DefaultFrameManager.getProjectComboBox`, called by the test's off-EDT
`getAllFrames()` count. That fixture read now runs through `SwingUiDispatcher.callAndWait` and has a recorder count
assertion. The run also recorded eight events in each of the two `ResourceIntervalTableKeyboardGuiAcceptanceTest`
methods and the `ResourceSheetRowPopupGuiAcceptanceTest` method. Their extended traces ended at fixture calls to
`Project.markSaved`, which then notified `DocumentFrame` on the test thread. Those save-state calls now run on the EDT
with recorder assertions. The focused physical run after these changes reported zero violations in all five tests.

The same Windows run had eight events in `U26SpreadsheetInputTransactionGuiAcceptanceTest`. Its captured application
frames ended in `RibbonControlPopups.lambda$installArrowHitArea` on the `Test worker` thread while an enabled property
changed. The focused physical rerun did not reproduce them. They remain visible in the historical run and are not
classified as fixture setup without a reproducible outer call path.

`counts` in `summary.json`: `log-warning`, `log-severe`, `uncaught`, `edt-stall`, `edt-violation`, `step`, `snapshot`.

## State snapshot

`GuiStateSnapshot` reads on the EDT. `gantt` holds `leftEdge`, `leftEdgeMillis`, `rightEdge`, `rightEdgeMillis`,
`originMillis`, `viewportX`, `viewportWidth` (`null` when the Gantt chart is not the active top view). Times are stored
GMT-read milliseconds and written as UTC (ADR-0003). `view`, `project` (with `undo`) and `tasks` follow the issue text.
The task list comes from `ProjectStateSnapshot`, which needs only a `Project`. A test makes the recorder find its
window with `GuiRunRecorder.attach(manager)`; otherwise it uses a showing `MainRibbonFrame`.

## Options

- `-PguiTestJfr=true`: starts a Java Flight Recording per test JVM, written to `<artifacts>/jfr/`.
- `-PguiTestFailOnUncaught=true` (system property `microproject.gui.failOnUncaught`): a test with an `uncaught`
  event or a `log-severe` record fails in its `afterEach`. Default `false`. `GuiRunRecorderTest` itself provokes both
  and so fails under this option.

## JSON scenarios

`.\gradlew.bat :microproject_ui:guiScenario` runs every `*.json` file in
`modules/microproject_ui/src/guiTest/resources/scenarios` through the real main window and ribbon, one test per file.
`-PguiScenarioDir=<dir>` runs the files of another directory instead. Each step writes a `step` event (with the Gantt
`leftEdge` / `rightEdge`) and a `state-<n>.json` snapshot into the run record. A failure names the scenario, the
1-based step number, the step JSON, and the expected and actual values.

```json
{
	"name": "link-unlink",
	"description": "optional",
	"fixture": { "tasks": [ { "name": "A", "durationDays": 2 }, { "name": "B" } ], "links": [] },
	"steps": [
		{ "select": { "tasks": ["A", "B"] } },
		{ "command": "RibbonLink" },
		{ "expect": { "task[B].predecessors": ["A"] } }
	]
}
```

`fixture` is either `{"file": "samples/x.mpo"}` (copied to a temp directory first) or `{"tasks": [...], "links": [...]}`.
A task has `name`, `durationDays` (default 1), `outlineLevel` (default 1) and `start` (default 2026-01-05T08:00).

| Step | Argument |
|---|---|
| `select` | `{"tasks": [names]}` or `{"rows": [1-based rows]}`; the second and later entries are Ctrl-clicked |
| `command` | ribbon command id; the button is found on the current tab, then on every tab |
| `key` | a `KeyStroke` string such as `"ctrl Z"`, sent to the task table (a leftover ribbon popup is closed first) |
| `edit` | `{"task": name or "row": n, "field": "Field.duration", "text": "3d"}`; click the cell, F2, type, Enter. Before the click it checks that the topmost component at the cell is the table (a Backstage page or other cover fails the step and names the covering component); after F2 it waits for the editor to be on the target row and view column, and otherwise cancels the edit with Escape and fails naming the target and the cell that was edited. In a random run (lenient) both failures are refusals |
| `tab` | a ribbon tab id such as `FileRibbonTask` (opens Backstage); the tab button is clicked |
| `scrollGantt` | `{"date": "2027-06-01T08:00"}`; the scroll is clamped to the chart's range |
| `dragDivider` | `{"dx": -150}`; moves the table/Gantt divider by that many pixels and waits for the chart to settle |
| `dialog` | `{"title": "text", "press": "escape" or "enter"}` for a modal dialog |
| `expect` | map of path to expected value (below) |
| `saveReload` | `"mpo"`: save, reload without the GUI, and compare the task state and the project's start and end |
| `snapshot` | label for an extra state snapshot |
| `invariant` | an invariant id from the random run (`summary-span`, `fs-order`, `outline-shape`, `save-reload`, `undo-all`); fails when it does not hold |

`expect` paths: `task[name].<field>` or `task#<row>.<field>` with field `name`, `outlineLevel` (top level is 1),
`summary`, `start`, `end`, `durationDays`, `parent`, `predecessors`; and `project.taskCount`, `undo.canUndo`,
`undo.canRedo`, `gantt.leftEdge`, `gantt.centre` (the date in the middle of the visible chart), `view.selectedTasks`,
`dialog`, `errors`. `"gantt.leftEdge": "unchanged"` holds when the left edge moved by at most one pixel since the
previous `gantt.*` expectation. Dates are UTC ISO strings compared by
prefix (`"2026-01-07"` matches `2026-01-07T08:00`).

## Random GUI runs

`.\gradlew.bat :microproject_ui:guiMonkey` generates steps from a seed, runs them in a real main window, and checks
invariants after every step. `-PguiMonkeySeed=<n>` runs one seed, `-PguiMonkeySeeds=<n>` runs seeds 1 to n (default:
seed 1), and `-PguiMonkeySteps=<n>` sets the number of steps (default 30). `GuiMonkeyAcceptanceTest` is not part of
`guiTest` (smoke or full); the weekly `GUI monkey` job of `gui-acceptance.yml` (also manual dispatch) runs 10 seeds and
is not a required check. The same seed always gives the same steps (`GuiMonkeyGenerator`, `java.util.SplittableRandom`).

The fixture has eight tasks in two outline levels and two finish-to-start links. The steps are `select`, `command`,
`key` (`ctrl Z`, `ctrl Y`), `edit` (a duration `1d` to `10d`, or a name) and `scrollGantt`. The commands come from
`src/guiTest/resources/monkey/commands.json`: only ribbon commands that stay inside the window, never a file chooser,
print dialog or external program. Every id must have an `<id>.action` entry in `menuInternal.properties`; an unknown id
fails before any step is generated.

A step that does not fit the current state (a disabled command, a row that does not exist, a cell that does not open
for editing) is refused and recorded as `refused` in its `step` event; it is not a violation. A modal dialog left
open by a step is recorded as `dialog` and closed with Escape (at most twice).

| Id | Holds when |
|---|---|
| `no-uncaught` | no new `uncaught` event |
| `no-severe-log` | no new `log-severe` event |
| `no-edt-stall` | no new `edt-stall` of 2000 ms or more |
| `no-stuck-dialog` | a modal dialog left by a step closes within two Escape presses |
| `summary-span` | a summary task starts with its earliest child and ends with its latest child |
| `fs-order` | with a finish-to-start link of lag 0, the later task does not start before the earlier one ends |
| `outline-shape` | outline levels are at least 1 and never more than one deeper than the row above |
| `ribbon-height` | the ribbon keeps the height it first had in the same display state (display mode, and whether the command bands are shown); collapsing with Ctrl+F1 changes the state, so it is not a violation. Every `step` event also records the state and height as `ribbon` |
| `save-reload` | after all steps, saving as MPO and reloading gives the same task state and project start and end (as `saveReload`) |
| `undo-all` | after all steps, Ctrl+Z until nothing can be undone (at most twice the step count) restores the first state |

The run stops at the first violation. The step list is then shrunk (`GuiMonkeyShrinker`): chunks of steps are removed,
half, a quarter, down to one step, and each candidate runs from the start in a fresh window; at most 40 runs or 10
minutes, and only a violation of the same id counts. Files are written to `<artifacts>/monkey/`:

- `summary.json`: one entry per seed: `violation` (id or `null`), `step`, `detail`, `minimalSteps`, `shrinkRuns`.
- `seed-<n>/repro.json` and `seed-<n>/minimal.json`: scenarios in the format above. They list the steps that ran (refused
  steps left out, closed dialogs written as `dialog` steps) and end with an `invariant` step for `summary-span`,
  `fs-order`, `outline-shape`, `ribbon-height`, `save-reload` and `undo-all`. `no-uncaught` and `no-severe-log` fail in any scenario run
  on their own; `no-edt-stall` and `no-stuck-dialog` have no replay step.

To keep a found bug as a regression test, fix it, then copy `minimal.json` into `src/guiTest/resources/scenarios/` under
a descriptive name. To check that it still fails before the fix:
`.\gradlew.bat :microproject_ui:guiScenario -PguiScenarioDir=<dir with minimal.json>`.
