# GraphicManager responsibilities

`com.microproject.ui.frame.GraphicManager` coordinates one application window.
This inventory fixes what the class owns, so that splitting it (#738) moves each
responsibility to one named owner instead of spreading it further. The sibling
inventory for a single document is `document-frame-responsibilities.md`.

Every method, nested class and field belongs to exactly one row. Counts and line
numbers are from the branch of #3480: 424 methods and nested classes (4,129
lines) and 55 fields in a file of 4,963 lines. "Members" does not count fields.

| # | Responsibility | Main symbols | State | Members | Lines | Destination, or reason to stay |
|---|---|---|---|---|---|---|
| 1 | Menu and ribbon actions | `addHandlers`, the nested `*Action` classes, recent reports, view bar | `actionsMap`, `resourceAction`, `TASK_ROUTED_COMMANDS`, `REPORT_ACTION_IDS`, `recentReportActions`, `viewBarVisibility`, `viewBarListener`, undo/redo and picker IDs | 166 | 2,199 | Leveling, move and timeline actions moved to `TaskCommandActions` (#738). `RibbonStateSynchronizer` reads its move and timeline list. Move remaining families separately. |
| 2 | Filter, group, sort and highlight | `SortOrderAction`, `refreshNamedFilterRibbon` | `viewTransforms`, font IDs | 2 | 50 | **Moved** (#3472): the choosers and the highlight to `ViewTransformCommands`, the contents of every ribbon list to `RibbonDropDownLists`. `SortOrderAction` moves with row 1. |
| 3 | Chart and sheet format commands | `drawingToolAction`, `confirmNetworkFormatOptions`, `formatText`, the timescale labels | none | 8 | 80 | **Moved** to `ViewFormatCommands` (#3480), which registers every command of the Format tabs. What is left is shared with commands of row 1 and moves with them. |
| 4 | Ribbon and command state | `setButtonState`, `syncGanttViewRibbonState`, `setZoomButtons`, `getMenuManager` | `ribbonState`, `menuManager`, `resourceType`, `taskType` | 13 | 48 | **Moved** to `RibbonStateSynchronizer` (#3471), which reads the active document of its window. A new command adds its enabled and selected rule there. |
| 5 | Window and frame registry | `getInstance`, `setCurrentFrame`, `addProjectFrame`, `getFrameForProject`, `namedFrame*`, `getActive*View` | `MANAGER_REGISTRY`, `documentGeneration`, `frameManager`, `container`, `frame`, `cleanedUp`, `jobQueue`, `projectFactory`, `logger`, `UI_DEBUG_PROPERTY` | 59 | 431 | **Stays.** This is the job of the class. Lookups already go through `GraphicManagerRegistry` and `FrameManager`. |
| 6 | Create and open documents | `doNewProjectDialog`, `doNewProjectNoDialog`, `loadLocalDocument`, `openLocalProject*`, `offerRecoveryAtStartup` | `newDocument`, `recentProjectStore`, `autoRecoveryManager`, `doingOpenDialog`, `fileName` | 21 | 100 | Opening files **moved** to `DocumentOpenCommands` (#3464), which also owns the desktop open queue. New documents, templates and the shared resource pool **moved** to `NewDocumentCommands` (#3469). The rest is delegation, the welcome dialog and recovery at startup. |
| 7 | Linked subprojects | `activateSubproject`, `refreshLinkedSubproject*`, `relinkMissingSubproject`, `insertSubproject`, `projectMergeService` | none | 12 | 45 | **Moved** to `LinkedSubprojectCommands` (#3458). These are its entry points and one test seam. |
| 8 | Dialog and chooser launchers | `editCalendarOptions`, `showTimescaleChooser`, `showLayoutChooser`, `doFind`, `applyZoom` | none | 30 | 254 | Move with the command family that opens each dialog (rows 2 and 3). |
| 9 | Start, rebuild and quit | `initView`, `finishInitialization`, `performExit`, `restartApplication` | `initialized`, `startupInitializationInProgress`, `initializationMonitor`, `applicationRestartCoordinator` | 13 | 124 | The quit sequence **moved** to `ApplicationQuitCoordinator` (#3457). Start **stays**: it builds the window this class coordinates. |
| 10 | Collaboration and external file changes | `initializeCollaboration`, `refreshProjectFromExternalFile` | none | 7 | 192 | Move to a coordinator next to `CollaborationHelper`. |
| 11 | Save | `saveLocalDocument`, `saveLocalProject`, `saveAsInFolder`, `finishDrawingTexts` | none | 7 | 37 | **Moved** to `DocumentSaveCommands` (#3464). These are its entry points and the folder helpers. `ProjectDocumentWorkflow` owns the write. |
| 12 | Close | `closeProjectFrame`, `closeDocumentWindow`, `closeProjectArtifacts` | `documentClose`, `retainingProjectArtifactsDuringFrameCleanup`, `projectArtifactLifecycleCoordinator` | 5 | 19 | **Moved** to `DocumentCloseCommands` (#3469). Releasing extracted MPO files **stays**: window cleanup uses it too. |
| 13 | Command results | `dispatchTaskCommand`, `publishTaskCommandOutcome`, `recordRibbonCommandResult`, `before*Route` | `lastRibbonCommandResult` | 29 | 154 | **Stays** until row 1 moves: the actions and the GUI tests read one result record here. |
| 14 | Progress lines | `canChangeProgressLineVisibility`, `setProgressLineVisibility`, `applyProgressLineSettings` | none | 3 | 10 | **Moved** to `ProgressLineCommands` (#3457). These three are its entry points. |
| 15 | Information and assignment dialogs | `executeInformation`, `showTaskInformationForSelection`, assignment dialog filter | the four dialog coordinators, `assignmentDialogTransformerInitializationClosure` | 16 | 146 | Mostly moved: `InformationSelectionResolver` and the dialog coordinators own the logic. The delegating methods stay. |
| 16 | Look and preferences | `getLafManager`, `getColorThemes`, `getPreferences` | `lafManager`, `badLAF`, `preferences`, `colorThemes` | 13 | 96 | **Stays.** Thin delegation to `LafManager` and `GlobalPreferences`. |
| 17 | Selection and model events | `selectionChanged`, `objectChanged`, `addHistory` | `lastNode`, `history` | 7 | 66 | **Stays.** This is the event bridge to the frames. |
| 18 | Workspace save and restore | `createWorkspace`, `restoreWorkspace`, nested `Workspace` | `workspaceRoot` | 6 | 38 | **Stays.** `Workspace` is a persisted class name: never move the nested class. |
| 19 | Print | `print`, `printPreview`, `savePDF` | none | 3 | 17 | **Stays.** Delegates to `PrintDocumentFactory`. |
| 20 | Document shortcuts | `installDocumentShortcuts`, `applyMicrosoftShortcuts`, `shortcutMenuAction`, `isCleanedUp` | none | 4 | 23 | **Moved** to `DocumentShortcuts` (#3454). These four are its entry points and accessors. |

## File size

| Change | Before | After |
|---|---|---|
| Document shortcuts to `DocumentShortcuts` (#3454) | 7,899 | 7,477 |
| Quit to `ApplicationQuitCoordinator`, progress lines to `ProgressLineCommands` (#3457) | 7,477 | 7,187 |
| Linked subprojects to `LinkedSubprojectCommands`, unused `CreateSubprojectEdit` removed (#3458) | 7,187 | 6,833 |
| Opening to `DocumentOpenCommands`, saving to `DocumentSaveCommands` (#3464) | 6,833 | 6,551 |
| New documents to `NewDocumentCommands`, closing to `DocumentCloseCommands` (#3469) | 6,551 | 6,317 |
| Command enabled and selected state to `RibbonStateSynchronizer` (#3471) | 6,317 | 5,893 |
| Ribbon lists to `RibbonDropDownLists`, filter, group and sort choosers to `ViewTransformCommands` (#3472) | 5,893 | 5,450 |
| Format tab commands to `ViewFormatCommands` (#3480) | 5,450 | 4,963 |
| Leveling, task moves and timeline registration to `TaskCommandActions` (#738), after the information pane changes in #3487 | 4,997 | 4,921 |

Add a row for every unit that moves. If the file grows, write the reason here.

## Split order

Each unit is one behavior-preserving pull request. Move the code first and keep
the existing entry points as delegation, then change the callers.

1. Self-contained units: shortcuts (row 20), quit (row 9), progress lines (row 14) and linked subprojects (row 7). Done.
2. Open and save (rows 6 and 11), new documents and close (rows 6 and 12). Done.
3. Ribbon state (row 4), filter commands (row 2) and format commands (row 3). Done.
4. Actions (row 1), one command family at a time.

New behavior goes to the destination class, not to `GraphicManager`.
