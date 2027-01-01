# Named work charts in the Report view

The Custom Report builder saves its Work Chart on the project. The Report chooser lists recognized saved charts and tables as different objects, including when their names match a built-in report. An unknown preset is not reinterpreted as a chart.

Opening a chart displays the figure without editing the project. A click inside the figure selects it and exposes **Chart Design → Legend**; the title, page margins, Escape, switching reports and changing documents do not select a chart. The command affects only the selected writable chart. A saved chart without the optional legend setting still shows its legend.

Chart bars use the builder's filtered tasks, without double-counting summaries. CSV exports the filtered table, not a picture. Preview, printing and PDF draw the same captured chart. Editing a different report, renaming or recreating an object, or making its document read-only does not authorize an edit to the originally selected object. A single Undo/Redo changes only the legend; other builder settings survive.

This covers the saved Work Chart only. Comparison charts, freely placed shapes, pictures and certification against a native Microsoft Project desktop are outside this scope.
