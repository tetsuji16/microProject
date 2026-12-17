# Issue #366 — report commands and task projection

| Ribbon command | View and data contract |
| --- | --- |
| Report | Built-in project reporting view. The Task Information report offers the canonical task-table column presets, including Earned Value - Cost. Preview and CSV are projections of the same report model. |
| Custom Report | Document-owned report builder. Blank, Chart, Table and Comparison remain the four template starts; named definitions remain reusable in the project, including after native MPO open/save. The built-in Earned Value - Cost starter applies the same configured task-column set to a table without saving a preset or changing filters, dates, sorting, assignments or schedule. The preview only shows tasks in the selected scope. Therefore an unfiltered report for five ordinary tasks has five task rows; an empty project or no filter matches has none. |
| Histogram | Resource Graph for the selected resource, with time-phased work, availability, peak units and excess allocation. |
| Chart | Separate report-chart view and filter cache, with Work, Actual Work and Remaining Work defaults and existing chart controls. |

The older reproduction reached the built-in Report view via the Custom Report command.
The rendering defect where rows were clipped despite being present in the report model
was fixed under #943. The Custom Report command now opens the builder instead of
silently opening that same built-in view again. It reuses its window for the current
document and closes with that document; choosing the predefined column set does not
create a project edit. On a read-only project, viewing and export stay available
but changing the stored custom report collection is disabled.

This change does not alter EVM calculations (#943), object formatting (#942),
the chart model, the MPO file structure, or the report renderer.

References: [Create a Project report](https://support.microsoft.com/en-us/project/create-a-project-report),
[Pick the right report in Project](https://support.microsoft.com/en-us/project/pick-the-right-report-in-project),
[View resource workloads and availability](https://support.microsoft.com/en-us/project/view-resource-workloads-and-availability-in-project-desktop),
[Overview of Project views](https://support.microsoft.com/en-us/project/overview-of-project-views).
