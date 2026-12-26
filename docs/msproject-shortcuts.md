# MS Project shortcut-key conformance

This document defines the Microsoft Project keyboard-shortcut conformance target for
microProject (issue #47). The owner decision (issue comment) is: *"Shouldn't be like
that, just a lack of the implementation. Will implement all of the shortcuts supported
by ms project."*

The authoritative shortcut list is Microsoft's own reference:
<https://support.microsoft.com/en-us/accessibility/project/keyboard-shortcuts-for-project>

## Root cause (why keyboard copy/cut/paste/delete "didn't work")

Historically, the app was a **ribbon** UI, not a classic menu-bar UI. The clipboard and most other
actions are only reachable through `JMenuItem.setAccelerator(...)`, and Swing only
dispatches a `JMenuItem` accelerator when that menu item lives in a **visible
`JMenuBar`**. In the ribbon shell there is no active menu bar, so those accelerators
never fire. `Ctrl+C`/`Ctrl+X` additionally relied on a component-level
`NodeListTransferHandler` binding that is fragile (and overridden by the spreadsheet's
own `Ctrl+V`/`Ctrl+D` input-map entries), so copy/cut were unreliable while paste
sometimes worked.

The robust fix reuses the app's existing **root-pane** shortcut layer
(`GraphicManager.addCtrlAccel(...)`, which installs on the `JRootPane` input map with
`WHEN_IN_FOCUSED_WINDOW` and uses the platform menu-shortcut mask). That layer already
works in the ribbon UI for `Ctrl+F/G/L/Z/Y/N/O/S/P/I` etc. We extend it to cover the
remaining MS Project editing / outline / information shortcuts via a single extracted
seam, `GraphicManager.applyMicrosoftShortcuts(InputMap, ActionMap)`, which all callers
delegate to through `putCtrlAccel` / `putShortcut`.

## Conformance table

Implemented in `DocumentShortcuts.install(InputMap, ActionMap)` (root-pane,
`WHEN_IN_FOCUSED_WINDOW`), which every caller reaches through `putCtrlAccel` / `putShortcut`.
"Maps to" names the existing handler/action that already exists in the codebase, so no new
command logic was needed — only global wiring. This is the document-wide shortcut layer. Sheet-local navigation and editor-focused
shortcuts also exist; their precedence and edit/IME state matter. The table records
source-level bindings, not complete native Microsoft Project behavioral parity.

| MS Project key | Behavior / comparison | microProject action or handler | Notes |
|---|---|---|---|
| `Ctrl+X` | Cut selected data | `ACTION_CUT` | Was missing globally (ribbon could not dispatch). |
| `Ctrl+C` | Copy selected data | `ACTION_COPY` | Was missing globally. |
| `Ctrl+V` | Paste copied/cut data | `ACTION_PASTE` | Global root-pane route (NodeListTransferHandler). `Ctrl+Shift+V` pastes values only. |
| `Ctrl+D` | Fill down a column | `ACTION_FILL_DOWN` | Global route → active spreadsheet `fillDownSelection()`. |
| `Delete` | Delete selected data / row | `ACTION_DELETE` | Global root-pane route (replaces the old `SpreadSheet` `KeyListener`). MS Project: `Delete` clears the selected cell when a single cell is selected, or deletes the row when the row is selected — both route through the existing `Delete` handler on the active spreadsheet. |
| `Ctrl+Z` | Undo | `ACTION_UNDO` | Already wired. |
| `Ctrl+Y` | Redo | `ACTION_REDO` | Already wired. |
| `Ctrl+F` / `Shift+F5` | Find | `ACTION_FIND` | Both open Find. |
| `F3` | Clear filter | `ACTION_CLEAR_FILTER` | Distinct from Find. |
| `F5` | Go To | `ACTION_GOTO` | Global route (was only `Ctrl+G`/`Ctrl+L`). |
| `Ctrl+G` / `Ctrl+L` | Go To | `ACTION_GOTO` | Already wired. |
| `Ctrl+F2` | Link tasks | `ACTION_LINK` | New. |
| `Ctrl+Shift+F2` | Unlink tasks | `ACTION_UNLINK` | New. |
| `Alt+Shift+Right` | Indent selected task | `ACTION_INDENT` | New MS-conformant binding (app also keeps `Ctrl+.`). |
| `Alt+Shift+Left` | Outdent selected task | `ACTION_OUTDENT` | New MS-conformant binding (app also keeps `Ctrl+,`). |
| `Alt+Shift+Up` | Move task up (entire task row selected) | `ACTION_MOVE_TASK_UP` | Already on spreadsheet + row header; reject a partial-cell selection. |
| `Alt+Shift+Down` | Move task down (entire task row selected) | `ACTION_MOVE_TASK_DOWN` | Already on spreadsheet + row header; reject a partial-cell selection. |
| `Alt+Shift+-` | Hide subtasks | `ACTION_COLLAPSE` | New MS-conformant binding (app also keeps `Ctrl+-` for row delete). |
| `Alt+Shift+=` | Show subtasks | `ACTION_EXPAND` | New MS-conformant binding (app also keeps `Ctrl++`/`Ctrl+=). On a Japanese keyboard, where "+" is Shift+";", `Alt+Shift+;` is bound too. |
| `Ctrl+Space` | Select the column | `SelectColumn` on active spreadsheet | New MS-conformant binding. |
| `Shift+Space` | Select the row | `SelectRow` on active spreadsheet | New MS-conformant binding. |
| `Ctrl+Shift+Space` | Select the entire sheet | `SelectAll` on active spreadsheet | New MS-conformant binding. |
| `Ctrl+Numpad Minus` | Delete the row containing the selected cell | `DELETE_ROW_ACTION` | Top-row minus is a microProject alias. |
| `Insert` | Add a new task | `ACTION_NEW` on active spreadsheet | The Microsoft reference qualifies Insert availability by subscription; microProject has this binding. |
| `F2` | Activate entry bar / edit field | edit selected cell on active spreadsheet | New global route (was only on spreadsheet). |
| `Shift+F2` | Display task/resource/assignment information | `ACTION_INFORMATION` | New. |
| `Ctrl+Shift+K` | Show the CCPM remaining-buffer (fever) chart | `ACTION_CCPM_BUFFER_STATUS` | New. CCPM is not an MS Project feature, so this uses a chord that does NOT collide with MS Project's reserved keys (Ctrl+B=Bold, Ctrl+Shift+B=set work to 100%). |
| `Ctrl+Shift+N` | Show the CCPM network | `ACTION_CCPM_NETWORK` | New. Avoids Ctrl+Shift+B (MSP: set work to 100%). |
| `Ctrl+Alt+C` | Open CCPM settings | `ACTION_CCPM_SETTINGS` | New. |
| `Ctrl+Shift+J` | Toggle the critical-chain Gantt overlay | `ACTION_TOGGLE_CRITICAL_CHAIN` | New. Avoids Ctrl+T (MSP: task information detail) and Ctrl+Shift+P (MSP: task information). |
| `Ctrl+Shift+F` | Font dialog | `ACTION_TEXT_STYLES` | Opens Text Styles; exact native dialog parity is not established. |
| `Ctrl+Delete` | Clear/reset the selected field | `ACTION_CLEAR_CONTENTS` | Distinct from row deletion. |
| `Ctrl+Shift+M` | Set manual scheduling | `ACTION_TASK_MODE_MANUAL` | Not milestone insertion. |
| `Ctrl+Shift+A` | Set automatic scheduling | `ACTION_TASK_MODE_AUTOMATIC` | Also has microProject alias Ctrl+Alt+M. |
| `Alt+Shift+Numpad *` | Show all tasks | `ExpandAllOutlineLevels` | All outline levels. |
| `Shift+Backspace` | Reduce selection to one field | `CommonSpreadSheet.handleTaskSheetReduceSelection` | Task sheet, outside editing. |
| `F8` | Extend selection mode | `CommonSpreadSheet.handleTaskCellExtension` | Active cell plus arrow keys; task sheet only. |
| `Alt+Home/End`, `Alt+Left/Right`, `Alt+PageUp/PageDown` | Timescale navigation | `GanttTimescaleKeys` | Gantt context; Microsoft documents page movement; exact microProject page distance is unmeasured. |
| `Ctrl+Shift+P` | Task Information | `ACTION_INFORMATION` | Also reachable via Shift+F2. |

## Spreadsheet edit-entry and shortcut precedence

The task spreadsheet adopts Excel-style direct cell entry.  microProject does not
have a separate Entry Bar, so an editable selected cell is edited in place.

1. Document shortcuts and editor-specific navigation have context-dependent precedence.  `Ctrl+Arrow`, `Alt+Shift+Arrow`,
   `Ctrl+Z` and `Ctrl+Y` must not start a new cell edit merely because a printable key is involved.
   Active text editors and IME composition have their own key handling.
2. The name-field editor has its own navigation and outline routes. In this
   context, the following are microProject behaviors, not a claim of native
   Microsoft Project editor parity:
   `Alt+Shift+Right` and `Alt+Shift+Left` indent/outdent;
   `Ctrl+Left`/`Ctrl+Right` collapse/expand; and
   `Ctrl+Up`/`Ctrl+Down` move to the first/last visible task row.
   Active edits must be handled before document navigation.
3. In a non-editing editable cell, a printable character starts in-place editing and
   replaces the existing value with that character.  The first IME composition starts
   the same in-place edit and replaces the existing value with the composed text.
   This is intentionally Excel-style direct entry, not an emulation of Project's
   Entry Bar.
4. `F2` starts in-place editing with the caret at the end of the existing value.
   `Enter` commits a valid value and moves selection one row down.  Invalid input or
   active IME composition prevents that commit/move.

The editor owns the keys in item 2 through its `WHEN_FOCUSED` input map.  This keeps
the shortcut resolution deterministic even though the text editor, rather than the
table, owns focus during cell editing.

### Remaining and context-dependent shortcuts

- `Shift+F4` (next match in an open Find dialog) is tracked by #3473.
- `F6` and `Shift+F6` involve focus navigation (for example, the Microsoft
  desktop side-pane section documents F6). Product behavior in each
  context remains unverified. `Shift+F8` and `Ctrl+PageUp/Down` also require
  separate verification; a generic key parser is not a binding.
- `Ctrl+Shift+V` maps to Paste Values on the task spreadsheet, while
  `Ctrl+V` follows the standard paste action.
- Some documented shortcuts are restricted to Project Online subscribers.
  Do not use the Microsoft reference's separate web/HTML/AJAX grid section
  as a desktop contract.
- The existing menu accelerator declarations may also serve menu presentation;
  verify the owning context, not only the displayed accelerator.

## Verification

Source anchors: `DocumentShortcuts.install`, `CommonSpreadSheet.handleTaskCellExtension`,
`CommonSpreadSheet.handleTaskSheetReduceSelection`, `SpreadSheet` clipboard
input map, and `GanttTimescaleKeys`. The Microsoft reference sections **Outline
a project** and **Select and edit in a sheet view** are the desktop comparison
for the above mappings. Related regression issues: #2661, #2667, #2867, #3126, #3127.

Existing tests and suggested physical checks (not a fresh execution report):

- `SpreadSheetEditingBindingsTest` / `SpreadSheetHierarchyNavigationTest` continue to
  assert the spreadsheet/row-header component bindings.
- `MicrosoftShortcutsRootPaneTest` asserts that the root-pane input map of the
  document frame resolves the MS-conformant keystrokes (`Ctrl+X/C/V/D`, `Ctrl+F2`,
  `Ctrl+Shift+F2`, `Alt+Shift+Left/Right`, `Shift+F2`, `Insert`, `Delete`, `F5`)
  to the expected action constants. The test drives `applyMicrosoftShortcuts` directly
  on a windowless `JPanel` so it runs headless.
- Manual (UI): launch `installDist`, open a sample, confirm Cut/Copy/Paste/Delete,
  Fill Down, Link/Unlink, Indent/Outdent (Alt+Shift+arrows), Insert (Insert key),
  Information (Shift+F2), Go To (F5) all respond to the keyboard.
