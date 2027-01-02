# Task mode and dependency-conflict specification

This document describes microProject's task-mode behavior for newly entered tasks and the deliberate difference from Microsoft Project desktop.

- Each project chooses the mode of newly created tasks with **New tasks are manually scheduled** in Project Information (#1841), the counterpart of Microsoft Project's File > Options > Schedule > New tasks created. It applies to tasks entered in a table, or inserted from the ribbon or the timeline; imported tasks and tasks replayed from a collaboration log keep the mode their source gives. Changing it does not change existing tasks.
- New microProject projects keep automatic scheduling as their default, unlike Microsoft Project desktop, whose new projects default to manual. Existing users' files and tests assume automatic entry, and a project that wants Microsoft Project's behavior can turn the option on.
- MPO stores the option in `settings.xml` as `<newTasks manual="true"/>`; an absent element means automatic, so MPO files written before #1841 open automatic even though their embedded MSPDI header carries MPXJ's default `NewTasksAreManual` value of 1. MSPDI and MPP imports read `NewTasksAreManual`, and MSPDI export writes the project's value.
- Switching a task to manual scheduling preserves its current start and finish dates.
- A manually scheduled task is not moved by later dependency recalculation. If its dates violate an enabled FS, SS, FF, or SF predecessor link (including lag), microProject keeps the entered dates and displays a warning indicator. The Task Information diagnostics tab explains the conflict and recommends corrective actions.
- Switching a task to automatic scheduling immediately recalculates it from dependencies, duration, calendars, and constraints.
- Automatically scheduled tasks normally move to satisfy predecessor links. If a date constraint prevents a consistent result, diagnostics report the dependency conflict and the existing constraint/negative-slack conditions.
- Inactive tasks and disabled links do not produce dependency-conflict warnings.
- Imported tasks retain the task mode supplied by the source format. Existing serialized project files retain their stored mode.

The default Entry table exposes the **Manually Scheduled** checkbox. Checked means manual scheduling; clearing it switches the task to automatic scheduling.

## Actual Start in the usage sheets

When entering or pasting **Actual Start** on an assignment row in **Task Usage** or
**Resource Usage**, enter a working instant in the assignment's effective calendar.
If the date precedes the task start or cannot be represented exactly by the assignment's
working-time delay, microProject rejects the edit instead of silently recording a
different date. The rejection does not start the task, change its schedule or create
an Undo entry. It also applies during validation of a multi-cell paste.

[Microsoft's Actual Start field reference](https://support.microsoft.com/en-gb/project/actual-start-fields)
documents assignment input in these views. It does not establish the native desktop
result for a weekend, lunch break, or a date before the task start. The refusal above
is microProject's data-preservation policy, not a claim of measured desktop parity.
