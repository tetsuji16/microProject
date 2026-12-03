# Issue #1796 — Timesheet completion columns

The Timesheet pane used a translated option name where spreadsheet setup expected a resource key. When the lookup missed, the generic assignment field list reached the dialog and tried to render earned-value fields on TimesheetAssignment rows. The pane now resolves its configuration once and passes the same field array to the view and the editable assignment snapshot.

| Verification | Result |
|---|---|
| Core option contract | The configured default, its ID, and its display name resolve to the completion fields. Unknown names fall back to the same fields. |
| Windows baseline | [Run 47083573934](https://github.com/tetsuji16/microProject/actions/runs/47083573934) on `e0d1eaacc` failed the order assertion and recorded 10 severe field exceptions. The failure screenshot shows earned-value columns in the Timesheet. |
| Windows fixed, Japanese at 100% | [Run 47085169007](https://github.com/tetsuji16/microProject/actions/runs/47085169007) on `20a8a8f65`, 1 passed with zero skipped tests or severe field logs. |
| Windows fixed, English at 100% | [Run 47085176879](https://github.com/tetsuji16/microProject/actions/runs/47085176879) on `20a8a8f65`, 1 passed with zero skipped tests or severe field logs. |

Both fixed runs contain a dialog screenshot. The test observes the eight configured columns in order, evaluates their cells on the event dispatch thread, and confirms that Escape restores the active view without changing assignment work or Undo availability. The changes leave project files and earned-value calculation untouched. The [issue and linked pull request](https://github.com/tetsuji16/microProject/issues/1796) record the completion checklist and required checks.
