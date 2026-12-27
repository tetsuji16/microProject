# GraphicManager responsibilities

`com.microproject.ui.frame.GraphicManager` coordinates one application window.
This inventory fixes what the class owns, so that splitting it (#738) moves each
responsibility to one named owner instead of spreading it further. The sibling
inventory for a single document is `document-frame-responsibilities.md`.

Every method, nested class and field belongs to exactly one row. Counts and line
numbers are after the last move below: 419 methods and nested classes (4,435
lines) and 56 fields in a file of 4,686 lines. "Members" does not count fields.

| # | Responsibility | Main symbols | State | Members | Lines | Destination, or reason to stay |
|---|---|---|---|---|---|---|
| 1 | Menu and ribbon actions | `addHandlers`, the nested `*Action` classes, recent reports, view bar | `actionsMap`, `viewBarVisibility`, `viewBarListener`, `resourceAction`, `RIBBON_TIMESCALE_ID`, `RIBBON_LOWER_VIEW_PICKER_ID`, `RIBBON_RECENT_REPORTS_ID`, `RECENT_REPORT_LIMIT`, `REPORT_ACTION_IDS`, `recentReportActions` | 53 | 800 | Moved, one class per family (#738): `FileCommandActions`, `ApplicationCommandActions` (options, help, exit), `ProjectCommandActions`, `LinkedProjectCommandActions` (subprojects and resource pools), `CriticalChainCommandActions`, `InformationCommandActions`, `TaskCommandActions` (whose move and timeline list `RibbonStateSynchronizer` reads) and `EditCommandActions` (undo, clipboard, find, fill, text format). View, chart, filter and sort commands are left. |
| 2 | Filter, group, sort and highlight | `SortOrderAction`, `refreshNamedFilterRibbon` | `viewTransforms`, font IDs | 1 | 5 | **Moved** (#3472): the choosers and the highlight to `ViewTransformCommands`, the contents of every ribbon list to `RibbonDropDownLists`. `SortOrderAction` moves with row 1. |
| 3 | Chart and sheet format commands | `drawingToolAction`, `confirmNetworkFormatOptions`, `formatText`, the timescale labels | none | 6 | 49 | **Moved** to `ViewFormatCommands` (#3480), which registers every command of the Format tabs. What is left is shared with commands of row 1 and moves with them. |
| 4 | Ribbon and command state | `setButtonState`, `syncGanttViewRibbonState`, `setZoomButtons`, `getMenuManager` | `ribbonState`, `menuManager`, `resourceType`, `taskType` | 17 | 129 | **Moved** to `RibbonStateSynchronizer` (#3471), which reads the active document of its window. A new command adds its enabled and selected rule there. |
| 5 | Window and frame registry | `getInstance`, `setCurrentFrame`, `addProjectFrame`, `getFrameForProject`, `namedFrame*`, `getActive*View` | `logger`, `UI_DEBUG_PROPERTY`, `MANAGER_REGISTRY`, `documentGeneration`, `frameManager`, `projectFactory`, `container`, `frame`, `jobQueue`, `cleanedUp`, `fileName` | 83 | 672 | **Stays.** This is the job of the class. Lookups already go through `GraphicManagerRegistry` and `FrameManager`. |
| 6 | Create and open documents | `doNewProjectDialog`, `doNewProjectNoDialog`, `loadLocalDocument`, `openLocalProject*`, `doWelcomeDialog`, `offerRecoveryAtStartup` | `documentOpen`, `newDocument`, `welcomeDialog`, `autoRecoveryManager`, `recentProjectStore` | 15 | 68 | Opening files **moved** to `DocumentOpenCommands` (#3464), which also owns the desktop open queue. New documents, templates and the shared resource pool **moved** to `NewDocumentCommands` (#3469), the welcome dialog to `WelcomeDialogCoordinator` (#738). The rest **stays**: entry points of the launcher and of recovery at startup, whose logic `AutoRecoveryManager` owns. |
| 7 | Linked subprojects | `activateSubproject`, `refreshLinkedSubproject*`, `relinkMissingSubproject`, `insertSubproject`, `projectMergeService` | none | 10 | 46 | **Moved** to `LinkedSubprojectCommands` (#3458). These are its entry points and one test seam. |
| 8 | Dialog and chooser launchers | `editCalendarOptions`, `showTimescaleChooser`, `showLayoutChooser`, `doFind`, `applyZoom` | none | 27 | 254 | Move with the command family that opens each dialog (rows 2 and 3). |
| 9 | Start, rebuild and quit | `initView`, `finishInitialization`, `performExit`, `restartApplication` | `initialized`, `startupInitializationInProgress`, `initializationMonitor`, `applicationRestartCoordinator` | 14 | 176 | The quit sequence **moved** to `ApplicationQuitCoordinator` (#3457). Start **stays**: it builds the window this class coordinates. |
| 10 | Collaboration and external file changes | `collaboration`, `getCollaborationUserKey` | `collaboration` | 1 | 4 | **Moved** to `CollaborationCoordinator` (#738): the session of each document, its shared view layout and the reload after an external change. The user key **stays**: open, save, recovery and collaboration read it here. |
| 11 | Save | `saveLocalDocument`, `saveLocalProject`, `saveAsInFolder`, `finishDrawingTexts` | none | 7 | 48 | **Moved** to `DocumentSaveCommands` (#3464). These are its entry points and the folder helpers. `ProjectDocumentWorkflow` owns the write. |
| 12 | Close | `closeProjectFrame`, `closeDocumentWindow`, `closeProjectArtifacts` | `documentClose`, `retainingProjectArtifactsDuringFrameCleanup`, `projectArtifactLifecycleCoordinator` | 5 | 26 | **Moved** to `DocumentCloseCommands` (#3469). Releasing extracted MPO files **stays**: window cleanup uses it too. |
| 13 | Command results | `dispatchTaskCommand`, `publishTaskCommandOutcome`, `recordRibbonCommandResult`, `before*Route` | `lastRibbonCommandResult` | 27 | 179 | **Stays** until row 1 moves: the actions and the GUI tests read one result record here. |
| 14 | Progress lines | `canChangeProgressLineVisibility`, `setProgressLineVisibility`, `applyProgressLineSettings` | none | 3 | 14 | **Moved** to `ProgressLineCommands` (#3457). These three are its entry points. |
| 15 | Information and assignment dialogs | `executeInformation`, `doInformationDialog`, `present*Dialog`, assignment dialog filter | `assignmentDialogCoordinator`, `informationDialogCoordinator`, `resourceMappingDialogCoordinator`, `assignmentDialogTransformerInitializationClosure` | 15 | 150 | Mostly moved: `InformationSelectionResolver` and the dialog coordinators own the logic, `InformationCommandActions` the commands (#738). What is left **stays**: other views open the dialogs here, and the route tests replace the two `present*Dialog` methods. |
| 16 | Look and preferences | `getLafManager`, `getColorThemes`, `getPreferences` | `lafManager`, `badLAF`, `preferences`, `colorThemes` | 8 | 60 | **Stays.** Thin delegation to `LafManager` and `GlobalPreferences`. |
| 17 | Selection and model events | `selectionChanged`, `objectChanged`, `addHistory` | `lastNode`, `history` | 5 | 61 | **Stays.** This is the event bridge to the frames. |
| 18 | Workspace save and restore | `createWorkspace`, `restoreWorkspace`, nested `Workspace` | `workspaceRoot` | 6 | 45 | **Stays.** `Workspace` is a persisted class name: never move the nested class. |
| 19 | Print | none | none | 0 | 0 | **Moved** to `FileCommandActions` (#738), next to its only callers. It delegates to `PrintDocumentFactory`. |
| 20 | Document shortcuts | `installDocumentShortcuts`, `applyMicrosoftShortcuts`, `shortcutMenuAction`, `isCleanedUp` | none | 4 | 30 | **Moved** to `DocumentShortcuts` (#3454). These four are its entry points and accessors. |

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
| Collaboration to `CollaborationCoordinator`, the welcome dialog to `WelcomeDialogCoordinator` (#738) | 4,921 | 4,686 |
| File, application, project, subproject, critical chain and information commands to six `*CommandActions` classes (#738) | 4,686 | 3,658 |
| Task commands to `TaskCommandActions`, editing commands to `EditCommandActions` (#738), after the Task Form changes in #3495 | 3,666 | 3,046 |

Add a row for every unit that moves. If the file grows, write the reason here.

## Split order

Each unit is one behavior-preserving pull request. Move the code first and keep
the existing entry points as delegation, then change the callers.

1. Self-contained units: shortcuts (row 20), quit (row 9), progress lines (row 14) and linked subprojects (row 7). Done.
2. Open and save (rows 6 and 11), new documents and close (rows 6 and 12). Done.
3. Ribbon state (row 4), filter commands (row 2) and format commands (row 3). Done.
4. Actions (row 1), one command family at a time.

New behavior goes to the destination class, not to `GraphicManager`.
