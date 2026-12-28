# GraphicManager responsibilities

`com.microproject.ui.frame.GraphicManager` coordinates one application window.
This inventory fixes what the class owns, so that splitting it (#738) moves each
responsibility to one named owner instead of spreading it further. The sibling
inventory for a single document is `document-frame-responsibilities.md`.

Every method, nested class and field belongs to exactly one row. Counts and line
numbers are after the last move below: 245 methods and nested classes (1,895
lines) and 50 fields in a file of 2,100 lines. "Members" does not count fields.

| # | Responsibility | Main symbols | State | Members | Lines | Destination, or reason to stay |
|---|---|---|---|---|---|---|
| 1 | Menu and ribbon actions | `addHandlers`, `getAction`, `doUndoRedo`, `syncTaskDiagnosticToggles`, `canSetTaskModeAutomatic` | `viewCommands`, `recentReports`, `actionsMap`, `RIBBON_TIMESCALE_ID`, `RIBBON_LOWER_VIEW_PICKER_ID`, `RIBBON_RECENT_REPORTS_ID` | 18 | 140 | **Moved**, one class per family (#738): `FileCommandActions`, `ApplicationCommandActions` (options, help, exit), `ProjectCommandActions`, `LinkedProjectCommandActions` (subprojects and resource pools), `CriticalChainCommandActions`, `InformationCommandActions`, `TaskCommandActions` (whose move and timeline list `RibbonStateSynchronizer` reads), `EditCommandActions` (undo, clipboard, find, fill, text format), `ViewCommandActions` (views, windows, view bar) and `RecentReports`. `addHandlers` **stays** as the one place that builds the action map, and so do the small checks that a command class shares with the Task Inspector, the ribbon state, the ribbon lists or the shortcuts. |
| 2 | Filter, group, sort and highlight | `refreshNamedFilterRibbon` | `viewTransforms`, `RIBBON_FONT_NAME_ID`, `RIBBON_FONT_SIZE_ID` | 1 | 5 | **Moved** (#3472, #738): the filter, group, sort and highlight commands to `ViewTransformCommands`, the contents of every ribbon list to `RibbonDropDownLists`. The refresh entry point **stays**: the document view host calls it when the view changes. |
| 3 | Chart and sheet format commands | `confirmNetworkFormatOptions`, `formatText` | none | 2 | 10 | **Moved** to `ViewFormatCommands` (#3480), `ChartStyleCommands` and `TimescaleCommands` (#738). The label lookup and the network confirmation **stay** as shared helpers of those classes; a test replaces the confirmation here. |
| 4 | Ribbon and command state | `setButtonState`, `syncGanttViewRibbonState`, `setZoomButtons`, `getMenuManager` | `ribbonState`, `menuManager`, `resourceType`, `taskType` | 17 | 129 | **Moved** to `RibbonStateSynchronizer` (#3471), which reads the active document of its window. A new command adds its enabled and selected rule there. |
| 5 | Window and frame registry | `getInstance`, `setCurrentFrame`, `addProjectFrame`, `getFrameForProject`, `namedFrame*`, `getActive*View` | `logger`, `UI_DEBUG_PROPERTY`, `MANAGER_REGISTRY`, `documentGeneration`, `frameManager`, `projectFactory`, `container`, `frame`, `jobQueue`, `cleanedUp` | 83 | 670 | **Stays.** This is the job of the class. Lookups already go through `GraphicManagerRegistry` and `FrameManager`. |
| 6 | Create and open documents | `doNewProjectDialog`, `doNewProjectNoDialog`, `loadLocalDocument`, `openLocalProject*`, `doWelcomeDialog`, `offerRecoveryAtStartup` | `documentOpen`, `newDocument`, `welcomeDialog`, `autoRecoveryManager`, `recentProjectStore` | 15 | 68 | Opening files **moved** to `DocumentOpenCommands` (#3464), which also owns the desktop open queue. New documents, templates and the shared resource pool **moved** to `NewDocumentCommands` (#3469), the welcome dialog to `WelcomeDialogCoordinator` (#738). The rest **stays**: entry points of the launcher and of recovery at startup, whose logic `AutoRecoveryManager` owns. |
| 7 | Linked subprojects | `activateSubproject`, `refreshLinkedSubproject*`, `loadFailureWarning`, `projectMergeService` | none | 8 | 38 | **Moved** to `LinkedSubprojectCommands` (#3458). These are its entry points, the load warning that collaboration also shows, and one test seam. |
| 8 | Dialog and chooser launchers | `editCalendarOptions`, `showAboutDialog`, `showHelpDialog`, `doFind` | `applicationInfoDialogCoordinator` | 7 | 46 | **Moved** with their commands (#738): timescale and zoom to `TimescaleCommands`, bar styles, text styles, gridlines and layout to `ChartStyleCommands`. Find and Calendar Options **stay**: the column menu and the working time dialog open them here too. |
| 9 | Start, rebuild and quit | `initView`, `finishInitialization`, `performExit`, `restartApplication` | `initialized`, `startupInitializationInProgress`, `initializationMonitor`, `applicationRestartCoordinator` | 14 | 176 | The quit sequence **moved** to `ApplicationQuitCoordinator` (#3457). Start **stays**: it builds the window this class coordinates. |
| 10 | Collaboration and external file changes | `collaboration`, `getCollaborationUserKey` | `collaboration` | 1 | 4 | **Moved** to `CollaborationCoordinator` (#738): the session of each document, its shared view layout and the reload after an external change. The user key **stays**: open, save, recovery and collaboration read it here. |
| 11 | Save | `saveLocalDocument`, `saveLocalProject`, `saveAsInFolder`, `finishDrawingTexts` | `documentSave` | 7 | 48 | **Moved** to `DocumentSaveCommands` (#3464). These are its entry points and the folder helpers. `ProjectDocumentWorkflow` owns the write. |
| 12 | Close | `closeProjectFrame`, `closeDocumentWindow`, `closeProjectArtifacts` | `documentClose`, `retainingProjectArtifactsDuringFrameCleanup`, `projectArtifactLifecycleCoordinator` | 5 | 26 | **Moved** to `DocumentCloseCommands` (#3469). Releasing extracted MPO files **stays**: window cleanup uses it too. |
| 13 | Command results | `dispatchTaskCommand`, `publishTaskCommandOutcome`, `recordRibbonCommandResult`, `before*Route` | `lastRibbonCommandResult` | 27 | 179 | **Stays.** The command classes, the sheets and the charts publish to this one result record, and so does the external command route; the route and GUI tests read it. The `before*Route` hooks are where the route tests observe a command. |
| 14 | Progress lines | `canChangeProgressLineVisibility`, `setProgressLineVisibility`, `applyProgressLineSettings` | none | 3 | 14 | **Moved** to `ProgressLineCommands` (#3457). These three are its entry points. |
| 15 | Information and assignment dialogs | `executeInformation`, `doInformationDialog`, `present*Dialog`, assignment dialog filter | `assignmentDialogCoordinator`, `informationDialogCoordinator`, `resourceMappingDialogCoordinator`, `assignmentDialogTransformerInitializationClosure` | 15 | 150 | The commands **moved** to `InformationCommandActions` (#738); `InformationSelectionResolver` and the dialog coordinators own the logic. The entry points **stay**: the table and the chart open the dialogs here, and the route tests replace the two `present*Dialog` methods. |
| 16 | Look and preferences | `getLafManager`, `getColorThemes`, `getPreferences` | `lafManager`, `badLAF`, `preferences`, `colorThemes` | 7 | 56 | **Stays.** Thin delegation to `LafManager` and `GlobalPreferences`. |
| 17 | Selection and model events | `selectionChanged`, `objectChanged`, `addHistory` | `lastSelectionKind`, `history` | 5 | 61 | **Stays.** This is the event bridge to the frames. |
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
| View, window and report commands to `ViewCommandActions` and `RecentReports`, zoom and timescale to `TimescaleCommands`, chart styles to `ChartStyleCommands`, filter and sort commands to `ViewTransformCommands`; four unused methods and fields removed (#738), after the follow command in #3509 | 3,060 | 2,100 |

Add a row for every unit that moves. If the file grows, write the reason here.

## Split order

Each unit was one behavior-preserving pull request: move the code first and keep
the existing entry points as delegation, then change the callers.

1. Self-contained units: shortcuts (row 20), quit (row 9), progress lines (row 14) and linked subprojects (row 7). Done.
2. Open and save (rows 6 and 11), new documents and close (rows 6 and 12). Done.
3. Ribbon state (row 4), filter commands (row 2) and format commands (row 3). Done.
4. Collaboration (row 10), the welcome dialog (row 6), and the actions (rows 1, 2, 3 and 8), one command family at a time. Done.

Every row now names the class it moved to or says why it stays. New behavior goes
to the destination class, not to `GraphicManager`; a new command goes to the class
of its family.
