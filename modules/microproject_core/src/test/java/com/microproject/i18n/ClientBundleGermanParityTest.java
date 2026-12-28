/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** Covers the German core additions, without permitting fallback from missing keys to English. */
class ClientBundleGermanParityTest {
	private static final String BASE = "/com/microproject/i18n/client";
	// The scope of #3737. Separate issues own the recurring-task, Units and invalid-input keys.
	private static final Set<String> TRANSLATED = Set.of("""
		AggregateOnly.readOnlyWarning
		AutoFilterDialog.Apply
		AutoFilterDialog.Clear
		AutoFilterDialog.Field
		AutoFilterDialog.NoValues
		AutoFilterDialog.Title
		Bar.baseline
		Bar.baseline1
		Bar.baseline10
		Bar.baseline2
		Bar.baseline3
		Bar.baseline4
		Bar.baseline5
		Bar.baseline6
		Bar.baseline7
		Bar.baseline8
		Bar.baseline9
		ButtonText.Apply
		ButtonText.Open
		ButtonText.OpenCopy
		CalendarDialogBox.DefaultEndTime
		CalendarDialogBox.DefaultStartTime
		CalendarDialogBox.DefaultsInvalid
		CalendarDialogBox.DefaultsNotSaved
		CalendarDialogBox.FiscalYearStartsIn
		CalendarDialogBox.ProjectNotEditable
		CalendarDialogBox.SessionDefaultsTitle
		CalendarDialogBox.ShowTimeInDates
		CalendarDialogBox.WeekStartsOn
		ChangeWorkingTimeDialogBox.CalendarTab
		ChangeWorkingTimeDialogBox.ExceptionAdd
		ChangeWorkingTimeDialogBox.ExceptionAddTitle
		ChangeWorkingTimeDialogBox.ExceptionDayOfMonth
		ChangeWorkingTimeDialogBox.ExceptionDetails
		ChangeWorkingTimeDialogBox.ExceptionDetailsTitle
		ChangeWorkingTimeDialogBox.ExceptionEndByDate
		ChangeWorkingTimeDialogBox.ExceptionEndDate
		ChangeWorkingTimeDialogBox.ExceptionFinish
		ChangeWorkingTimeDialogBox.ExceptionFrequency
		ChangeWorkingTimeDialogBox.ExceptionInvalidRange
		ChangeWorkingTimeDialogBox.ExceptionMonth
		ChangeWorkingTimeDialogBox.ExceptionName
		ChangeWorkingTimeDialogBox.ExceptionNameRequired
		ChangeWorkingTimeDialogBox.ExceptionOccurrences
		ChangeWorkingTimeDialogBox.ExceptionOrdinal
		ChangeWorkingTimeDialogBox.ExceptionPattern
		ChangeWorkingTimeDialogBox.ExceptionPattern.DAILY
		ChangeWorkingTimeDialogBox.ExceptionPattern.MONTHLY
		ChangeWorkingTimeDialogBox.ExceptionPattern.WEEKLY
		ChangeWorkingTimeDialogBox.ExceptionPattern.YEARLY
		ChangeWorkingTimeDialogBox.ExceptionRecurring
		ChangeWorkingTimeDialogBox.ExceptionRelative
		ChangeWorkingTimeDialogBox.ExceptionRemove
		ChangeWorkingTimeDialogBox.ExceptionStart
		ChangeWorkingTimeDialogBox.ExceptionWeekday
		ChangeWorkingTimeDialogBox.ExceptionWeekdaysOnly
		ChangeWorkingTimeDialogBox.ExceptionWorking
		ChangeWorkingTimeDialogBox.ExceptionsTab
		ChangeWorkingTimeDialogBox.ImportNonWorkingDays
		ChangeWorkingTimeDialogBox.ImportNonWorkingDaysFilter
		ChangeWorkingTimeDialogBox.WorkWeekAdd
		ChangeWorkingTimeDialogBox.WorkWeekDetails
		ChangeWorkingTimeDialogBox.WorkWeekEdit
		ChangeWorkingTimeDialogBox.WorkWeekInvalidTime
		ChangeWorkingTimeDialogBox.WorkWeekName
		ChangeWorkingTimeDialogBox.WorkWeekNameRequired
		ChangeWorkingTimeDialogBox.WorkWeekRemove
		ChangeWorkingTimeDialogBox.WorkWeekTimePairRequired
		ChangeWorkingTimeDialogBox.WorkWeekTimeRequired
		ChangeWorkingTimeDialogBox.WorkWeeksTab
		Collaboration.AnotherUser
		Collaboration.ExternalChangeMessage
		Collaboration.ExternalChangeTitle
		Collaboration.FillMultipleDocuments
		Collaboration.LockBusy
		Collaboration.LockOperationChanged
		Collaboration.LockOperationInProgress
		Collaboration.MetadataBusy
		Collaboration.SaveCopy
		Collaboration.SessionClosing
		Collaboration.TaskLockedBy
		Collaboration.TaskNotChangedLocked
		ColumnDialog.Filter
		ColumnDialog.Filter.ToolTip
		Command.UpdateProject
		Date.Half1
		Date.Half2
		Date.Quarter1
		Date.Quarter2
		Error.OutOfMemory
		Error.accountExpired
		Error.projectDoesNotExist
		Error.restart
		Error.roleCantRunClient
		Field.baseline#Cost
		Field.baseline#Duration
		Field.baseline#Finish
		Field.baseline#Start
		Field.baseline#Work
		Field.displayOnTimeline
		Field.fontBold
		Field.fontFamily
		Field.fontItalic
		Field.fontSize
		Field.fontStrikethrough
		Field.hiddenTask
		Field.ignoreWarnings
		Field.inactiveTask
		Field.manuallyScheduled
		Field.newTasksManual
		Field.percentAlloc
		Field.sourceProject
		Field.subprojectStatus
		Field.warning
		File.LegacyPod
		Filter.LateStarting
		Filter.StartingWithinTwoWeeks
		Filter.StartingWithinWeek
		FindDialog.Down
		FindDialog.FindNext
		FindDialog.FindNext.tooltip
		FindDialog.FindPrevious
		FindDialog.FindPrevious.tooltip
		FindDialog.MatchCase
		FindDialog.NoMatches
		FindDialog.Replace
		FindDialog.ReplaceAll
		FindDialog.ReplaceWith
		FindDialog.Replaced
		FindDialog.Search
		FindDialog.Up
		FormatPainter.Undo
		Gantt.FormatBar.automatic
		Gantt.FormatBar.barColor
		Gantt.FormatBar.barShape
		Gantt.FormatBar.chooseColor
		Gantt.FormatBar.color
		Gantt.FormatBar.end
		Gantt.FormatBar.endColor
		Gantt.FormatBar.fillColor
		Gantt.FormatBar.middle
		Gantt.FormatBar.middleColor
		Gantt.FormatBar.milestoneShape
		Gantt.FormatBar.moreColors
		Gantt.FormatBar.reset
		Gantt.FormatBar.sample
		Gantt.FormatBar.shapeDiamond
		Gantt.FormatBar.shapeSquare
		Gantt.FormatBar.shapeTriangleDown
		Gantt.FormatBar.shapeTriangleUp
		Gantt.FormatBar.start
		Gantt.FormatBar.startColor
		Gantt.FormatBar.title
		Gantt.Popup.annotationHidden
		Gantt.Popup.annotationResourceNames
		Gantt.Popup.annotationTaskNames
		Gantt.Popup.annotationTextMenu
		Gantt.Popup.showProgressLine
		HistoricalFlat.protectedSchedule
		Info.resourceView
		InformationDialog.DraftConflict
		InformationDialog.PendingTarget
		InformationDialog.RebuildDraft
		InformationDialog.RebuildKeptEdits
		InformationDialog.RebuildSeveralDrafts
		LevelResource.prompt
		LevelResource.title
		LocaleDialog.ColumnClient
		LocaleDialog.ColumnCode
		LocaleDialog.ColumnMenu
		LocaleDialog.FileStatusFormatError
		LocaleDialog.FileStatusMissing
		LocaleDialog.FileStatusOk
		Message.ImportOldFormatError
		Message.LinkCannotBeOpened
		Message.LinkConfirmOpenFile
		Message.LinkDialogTitle
		Message.LinkNoBaseFolder
		Message.LocalOperationError
		Message.OpenImportedProjectReadOnlyWithoutMerging
		Message.actualWorkOwnerClosed
		Message.aggregateActualWorkInexact
		Message.aggregateActualWorkNoWeights
		Message.aggregateActualWorkUnsupported
		Message.assignmentsNotRestored
		Message.assignmentsNotRestoredMore
		Message.badLocaleDirectory
		Message.cannotAssignRecordedWork
		Message.cantLinkToReadOnly
		Message.circularSubproject
		Message.circularSubprojectChain
		Message.clearCompleteNeedsProgress
		Message.closeCollaborationBusy
		Message.closeDocumentChangedWhileWaiting
		Message.closeSaveExportOnly
		Message.closeSaveNeedsNativeTarget
		Message.closeSaveRevisionNotConfirmed
		Message.closeSaveTargetsLinkedProject
		Message.closeSaveUnloadedLinkNeedsNewTarget
		Message.confirmMoveRows
		Message.contentUncertain
		Message.dependencyAlreadyExistsForEdit
		Message.dependencyChangedWhileEditing
		Message.dependencyHistoryBlocked
		Message.dependencyHistoryLocked
		Message.dependencyLockBusy
		Message.dependencyReadOnly
		Message.dependencySelectionChanged
		Message.dependencyTaskLocked
		Message.experimentalMppExport
		Message.externalAttachment
		Message.externalDatesMissing
		Message.externalDatesMissingLink
		Message.externalLoadReason.ACCESS_DENIED
		Message.externalLoadReason.INVALID_FILE
		Message.externalLoadReason.NOT_FOUND
		Message.externalLoadReason.TRANSIENT_FAILURE
		Message.externalRefreshFailed
		Message.externallyUpdated
		Message.failureDetails
		Message.fitToHeightAutomatic
		Message.linkedNoFileToRefresh
		Message.linkedNoFileToSave
		Message.linkedNotSavedContentUncertain
		Message.linkedNotSavedReadOnly
		Message.linkedNotSavedReadOnlyReference
		Message.linkedOpenAccessDenied
		Message.linkedOpenInvalid
		Message.linkedOpenMissing
		Message.linkedReferenceKept
		Message.linkedRefreshFailed
		Message.linkedReloadFailed
		Message.linkedReplaceFailed
		Message.linkedSaveFailed
		Message.linkedSaveNeedsMpo
		Message.linkedUnsaved
		Message.linkedUnsavedDiscard
		Message.linkedUnsavedSave
		Message.linkedUnsavedTitle
		Message.localeChange
		Message.mppExportExists
		Message.mspdiAssignmentCustomFieldsNotImported
		Message.noTimesheetAssignments
		Message.openExternalDates
		Message.openLocalProjectExternalRefreshDeferred
		Message.openLocalProjectIdentityConflict
		Message.openLocalProjectIdentityConflictBlocking
		Message.openLocalProjectIdentityConflictNamed
		Message.openLocalProjectIdentityConflictOccupied
		Message.openLocalProjectPathChanged
		Message.openLocalProjectSidecarConflict
		Message.openLocalProjectWaitForSave
		Message.overtimeInconsistent
		Message.overtimeNotKept
		Message.overwriteFileConfirmation
		Message.pasteRowsFailed
		Message.progressHistoryKeptNewerEdits
		Message.projectAccessDenied
		Message.projectInvalid
		Message.projectNotFound
		Message.projectWindowsArrangementTooSmall
		Message.projectWindowsButton
		Message.projectWindowsTooltip
		Message.projectsUnchanged
		Message.readOnlySubproject
		Message.readOnlyTask
		Message.replaceCannotPreserveAllocation
		Message.replaceCollaborationLockBusy
		Message.replaceCollaborationLockedTask
		Message.replacementAlreadyReferenced
		Message.replacementFileMissing
		Message.replacementPathInvalid
		Message.resourceAmountsNotImported
		Message.resourceHistoryOwnerChanged
		Message.resourcePoolSaveFirst
		Message.saveBlockedByClose
		Message.saveConflictRecovery
		Message.saveError
		Message.saveErrorTmpFile
		Message.saveExternalChanged
		Message.saveExternalDatesConflict
		Message.saveExternalReference
		Message.saveExternalScope
		Message.saveLockRecovery
		Message.saveRetryRequired
		Message.saveRevisionNotConfirmed
		Message.saveTargetOpenInAnotherWindow
		Message.saveViewChanged
		Message.selectedProjectAccessDenied
		Message.selectedProjectInvalid
		Message.selectedProjectNotFound
		Message.sharedHistoryOwnerClosed
		Message.sharedResourceEditUnavailable
		Message.sharedResourceHistoryChanged
		Message.subprojectCut
		Message.subprojectFileIdentityConflict
		Message.subprojectMissing
		Message.subprojectPathConfirm
		Message.subprojectPathRefused
		Message.tasksNotRestored
		Message.teamPlannerSubMinuteHandover
		Message.teamPlannerUnassignedWorkMismatch
		Message.tooManyTasksSelectedToList
		Message.unsavedProject
		Message.unsupportedFractionalDependencyLag
		Message.xlsxExportCcpmState
		Message.xlsxExportReopenCheckFailed
		MoveProjectDialog.Button
		MoveProjectDialog.NewStartDate
		MoveProjectDialog.Title
		Network.MoveBox.title
		Network.Popup.layoutRelatedTasks
		PageSetupDialog.Margins
		PageSetupDialog.Margins.Bottom
		PageSetupDialog.Margins.Left
		PageSetupDialog.Margins.Right
		PageSetupDialog.Margins.Top
		PageSetupDialog.NotPDFPrintServiceForWebDefault
		PageSetupDialog.NotValidPrinter
		PageSetupDialog.Orientation
		PageSetupDialog.Orientation.Landscape
		PageSetupDialog.Orientation.Portrait
		PageSetupDialog.Orientation.ReverseLandscape
		PageSetupDialog.Paper
		PageSetupDialog.PaperFormat.Custom
		PageSetupDialog.PaperSize
		PageSetupDialog.PaperSizeSettings.Custom
		PageSetupDialog.PaperSizeSettings.Custom.Height
		PageSetupDialog.PaperSizeSettings.Custom.Width
		PageSetupDialog.PaperSizeSettings.SinglePage
		PageSetupDialog.PrinterPDFService
		PageSetupDialog.Printers
		PageSetupDialog.SaveSettings
		PageSetupDialog.SaveSettings.ToolTip
		PageSetupDialog.Scaling
		PageSetupDialog.Scaling.ConstrainProportions
		PageSetupDialog.Scaling.FitTo
		PageSetupDialog.Scaling.FitToHeight
		PageSetupDialog.Scaling.FitToWidth
		PageSetupDialog.Scaling.ScaleTo
		PageSetupDialog.Scaling.ScaleToHeight
		PageSetupDialog.Scaling.ScaleToWidth
		PageSetupDialog.Settings.Label
		PageSetupDialog.ShowGantt
		PageSetupDialog.ShowParts
		PageSetupDialog.ShowSpreadSheet
		PageSetupDialog.Title
		PasteSpecial.Paste
		PasteSpecial.PasteInsert
		PasteSpecial.PasteValues
		PasteSpecial.Prompt
		PasteSpecial.Title
		ProjectInformationDialog.StatusDateTooltip
		Release.version
		Report.name.ProjectDetails
		Report.name.ResourceInformation
		Report.name.TaskInformation
		Report.name.WhoDoesWhat
		ReportPreview.Page
		ReportPreview.RenderError
		ReportView.BandedRows
		ReportView.ExportCsv
		ReportView.NamedTable
		ReportView.NamedUnavailable
		ReportView.ShowGantt
		ResourceInformationDialog.DraftConflict
		ResourceLevelingService.PresentationName
		ResourceSortOrder.Ascending
		ResourceSortOrder.Descending
		ResourceSortOrder.None
		ResourceSortOrder.Order
		ResourceSortOrder.SortBy
		ResourceSortOrder.ThenBy
		ResourceSortOrder.Title
		ResourceSortOrder.ViewOnly
		ResourceType.Cost
		ResourceType.Labor
		ResourceType.incompatibleRateTable
		ResourceType.invalidPriceAmount
		ResourceType.invalidPriceUnit
		ResourceType.invalidQuantity
		ResourceType.materialOvertime
		ResourceType.materialPrice
		ResourceType.protectedAssignment
		ResourceType.rateHistoryChanged
		ResourceType.rateOwnerRequired
		ResourceType.rateRepairSingleEdit
		ResourceView.ToMoveAProtectedResource
		SharedResourcePool.ambiguousIdentities
		SharedResourcePool.choosePool
		SharedResourcePool.choosePrecedence
		SharedResourcePool.noReference
		SharedResourcePool.noSavedPool
		SharedResourcePool.poolNotOpen
		SharedResourcePool.poolPrecedence
		SharedResourcePool.readOnlyOwner
		SharedResourcePool.saveBeforeRefresh
		SharedResourcePool.saveBeforeUse
		SharedResourcePool.sharerPrecedence
		SharedResourcePool.sourcePoolInUse
		SharedResourcePool.title
		SheetTextStyles.BarLabel
		SheetTextStyles.Dialog.title
		SheetTextStyles.Item
		SheetTextStyles.Undo
		Sort.KeepOutline
		Sort.KeepOutlineNote
		Sort.Secondary
		Sort.Tertiary
		Sorter.PercentComplete
		SplitView.accessibleDescription
		SplitView.accessibleName
		SplitView.leftPaneAccessibleName
		SplitView.rightPaneAccessibleName
		SpreadSheet.accessibleDescription
		SpreadSheet.accessibleName
		SpreadSheet.rowHeaderAccessibleDescription
		SpreadSheet.rowHeaderAccessibleName
		SpreadSheetColumnMenu.AlignCenter
		SpreadSheetColumnMenu.AlignDefault
		SpreadSheetColumnMenu.AlignLeft
		SpreadSheetColumnMenu.AlignRight
		SpreadSheetColumnMenu.Alignment
		SpreadSheetColumnMenu.AutoFilter
		SpreadSheetColumnMenu.CellWrap
		SpreadSheetColumnMenu.FieldSettings
		SpreadSheetColumnMenu.HeaderWrap
		Spreadsheet.Action.pasteInsert
		Spreadsheet.Task.baseline
		Spreadsheet.nameOnly
		StatusBar.Dragging
		StatusBar.ExtendTaskSelection
		StatusBar.ExternalRefreshKeptUnsaved
		StatusBar.ExternalRefreshLocksUnchecked
		StatusBar.ExternalRefreshRetrying
		StatusBar.Interval.Custom
		StatusBar.Interval.Day
		StatusBar.Interval.Days
		StatusBar.Interval.HalfYear
		StatusBar.Interval.Hour
		StatusBar.Interval.Hours
		StatusBar.Interval.Millisecond
		StatusBar.Interval.Minute
		StatusBar.Interval.Month
		StatusBar.Interval.Months
		StatusBar.Interval.Quarter
		StatusBar.Interval.Second
		StatusBar.Interval.Week
		StatusBar.Interval.Weeks
		StatusBar.Interval.Year
		StatusBar.Interval.Years
		StatusBar.Linking
		StatusBar.NewTasks
		StatusBar.NewTasks.ReadOnlyTooltip
		StatusBar.NewTasks.Tooltip
		StatusBar.Panning
		StatusBar.Ready
		StatusBar.Resizing
		StatusBar.Scale.BiMonthly
		StatusBar.Scale.Daily
		StatusBar.Scale.DetailedWeekly
		StatusBar.Scale.HalfYearly
		StatusBar.Scale.Hourly
		StatusBar.Scale.Minute
		StatusBar.Scale.Monthly
		StatusBar.Scale.Quarterly
		StatusBar.Scale.Weekly
		StatusBar.Scale.Yearly
		StatusBar.ScaleHierarchy
		StatusBar.SelectedResources
		StatusBar.SelectedTasks
		StatusBar.Splitting
		StatusBar.UpdatingProgress
		StatusBar.WorkspaceConflict
		StatusBar.WorkspaceRecoveryUnresolved
		StatusBar.Zoom
		StatusBar.ZoomSemantic
		StatusDateDialog.Date
		StatusDateDialog.NotSet
		StatusDateDialog.Title
		Styles.Annotation.assignment
		Styles.Annotation.critical
		Styles.Annotation.summary
		Styles.Bar.Row.baseline
		Styles.Bar.Row.baseline1
		Styles.Bar.Row.baseline10
		Styles.Bar.Row.baseline2
		Styles.Bar.Row.baseline3
		Styles.Bar.Row.baseline4
		Styles.Bar.Row.baseline5
		Styles.Bar.Row.baseline6
		Styles.Bar.Row.baseline7
		Styles.Bar.Row.baseline8
		Styles.Bar.Row.baseline9
		Styles.Bar.standard
		Styles.Gantt.showRows
		Summary.CountFirstSublevel
		TaskFill.title
		TaskIndicatorsComponent.DependencyConflict
		TaskIndicatorsComponent.IgnoredDependencyConflict
		TaskInformationDialog.BarColor
		TaskInformationDialog.Cause
		TaskInformationDialog.Diagnostics
		TaskInformationDialog.FontColor
		TaskInformationDialog.Issue
		TaskInformationDialog.Recommendation
		TaskInformationDialog.Severity
		TaskInformationDialog.TextStyle
		TaskInspector.ActualStartAssignments
		TaskInspector.ActualStartValue
		TaskInspector.AssignmentActualStart
		TaskInspector.Assignments
		TaskInspector.Automatic
		TaskInspector.AutomaticMode
		TaskInspector.Calendar
		TaskInspector.Constraint
		TaskInspector.ConstraintValue
		TaskInspector.Inherit
		TaskInspector.LevelingDelay
		TaskInspector.ManualMode
		TaskInspector.MatchesSummaryFinish
		TaskInspector.MatchesSummaryStart
		TaskInspector.None
		TaskInspector.NoneDetected
		TaskInspector.Nonworking
		TaskInspector.PredecessorDocument
		TaskInspector.PredecessorHidden
		TaskInspector.PredecessorIdentity
		TaskInspector.PredecessorUnavailable
		TaskInspector.PredecessorValue
		TaskInspector.Predecessors
		TaskInspector.ProjectCalendar
		TaskInspector.Refresh
		TaskInspector.RefreshGuidance
		TaskInspector.SchedulingMode
		TaskInspector.SelectTask
		TaskInspector.ShowIndicators
		TaskInspector.Subtasks
		TaskInspector.SummaryConstraint
		TaskInspector.TaskDates
		TaskInspector.TopLevel
		TaskMode.auto
		TaskMode.manual
		TaskMove.customPrompt
		TaskMove.customTitle
		Text.Country
		Text.DefaultLocale
		Text.ExternalLocale
		Text.ExternalLocaleDirectory
		Text.ExternalLocaleDirectoryExport
		Text.ExternalLocaleDirectorySet
		Text.ExternalLocaleDirectoryUpdate
		Text.ExternalLocaleUse
		Text.Language
		Text.LocaleDialog
		Text.Locales
		Text.Overallocated
		Text.Resources
		Text.Timesheet
		Text.UnnamedResource
		Text.badJavaVendor
		Text.confirmOverwrite
		Text.doNotShowAgain
		Text.experimentalMppExport
		Text.materialDistribution
		Text.materialOvertimeRate
		Text.newPODVersion
		Text.rightClickForOptions
		Text.tryPODTitle
		UnlinkDialog.SelectDependency
		UnlinkDialog.Title
		View.ProjectReport
		View.Report
		View.ResourceReport
		View.TaskInformation.Assignments
		View.TaskReport
		Warn.lockMessage
		Warn.resourcePoolCannotOpen
		Warn.resourcePoolOpen
		WorkingHours.DayLine
		WorkingHours.DayRange
		WorkingHours.List
		WorkingHours.TimeRange
		""".strip().split("\\R"));
	// These labels are German and English cognates, proper names, placeholders or deliberate empty strings.
	private static final Set<String> SAME = Set.of(
		"StatusBar.Zoom",
		"StatusBar.ZoomSemantic",
		"StatusBar.ScaleHierarchy",
		"StatusBar.Interval.Millisecond",
		"ChangeWorkingTimeDialogBox.WorkWeekEdit",
		"ChangeWorkingTimeDialogBox.WorkWeekName",
		"ChangeWorkingTimeDialogBox.ExceptionDetails",
		"ChangeWorkingTimeDialogBox.ExceptionName",
		"PageSetupDialog.PrinterPDFService",
		"PageSetupDialog.ShowGantt",
		"PageSetupDialog.NotPDFPrintServiceForWebDefault",
		"Collaboration.ExternalChangeTitle",
		"Date.Quarter1",
		"Date.Half1",
		"AutoFilterDialog.Title",
		"SpreadSheetColumnMenu.AutoFilter",
		"Spreadsheet.nameOnly",
		"Styles.Bar.standard",
		"LocaleDialog.FileStatusOk",
		"Release.version",
		"WorkingHours.List",
		"WorkingHours.DayLine",
		"Message.failureDetails",
		"WorkingHours.TimeRange",
		"WorkingHours.DayRange"
	);
	private static final Pattern ARGUMENT = Pattern.compile("\\{\\d+(?:,[^{}]*)?}");

	private static Properties load(String suffix) throws IOException {
		var result = new Properties();
		try (var stream = ClientBundleGermanParityTest.class.getResourceAsStream(BASE + suffix + ".properties")) {
			assertNotNull(stream);
			result.load(stream);
		}
		return result;
	}

	@Test
	void germanDefinesEveryNonRecurringCoreKey() throws IOException {
		var baseline = load("");
		var german = load("_de");
		var missing = new TreeSet<>(baseline.stringPropertyNames());
		missing.removeAll(german.stringPropertyNames());
		missing.removeIf(k -> k.startsWith("RecurringTaskDialog."));
		assertTrue(missing.isEmpty(), () -> "German core keys missing: " + missing);
	}

	@Test
	void translationsKeepMessageArgumentsAndLineBreaks() throws IOException {
		var baseline = load("");
		var german = load("_de");
		for (String key : TRANSLATED) {
			String original = baseline.getProperty(key);
			String translated = german.getProperty(key);
			assertNotNull(original, key);
			assertNotNull(translated, key);
			if (!SAME.contains(key))
				assertNotEquals(original, translated, key);
			var originalArguments = ARGUMENT.matcher(original).results().map(java.util.regex.MatchResult::group).sorted().toList();
			var translatedArguments = ARGUMENT.matcher(translated).results().map(java.util.regex.MatchResult::group).sorted().toList();
			assertEquals(originalArguments, translatedArguments, key + " arguments");
			assertEquals(original.chars().filter(ch -> ch == '\n').count(),
				translated.chars().filter(ch -> ch == '\n').count(), key + " line breaks");
			if (!originalArguments.isEmpty()) {
				var format = new MessageFormat(translated, Locale.GERMANY);
				Object[] arguments = new Object[format.getFormatsByArgumentIndex().length];
				Arrays.setAll(arguments, i -> "ARGUMENT_" + i);
				String rendered = format.format(arguments);
				for (int i = 0; i < arguments.length; i++) {
					if (originalArguments.contains("{" + i + "}"))
						assertTrue(rendered.contains(arguments[i].toString()), key + " argument " + i);
				}
			}
		}
	}

	@Test
	void germanResourceBundleUsesActualVisibleGermanCoreLabels() {
		ResourceBundle german = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.GERMANY);
		assertEquals("Überstundensatz", german.getString("Field.overtimeRate"));
		assertEquals("Bereit", german.getString("StatusBar.Ready"));
		assertEquals("Neue Vorgänge: {0}", german.getString("StatusBar.NewTasks"));
		assertEquals("Automatisch geplant", german.getString("TaskMode.auto"));
		assertEquals("Manuell geplant", german.getString("TaskMode.manual"));
		assertEquals("Suchrichtung:", german.getString("FindDialog.Search"));
		assertEquals("Groß-/Kleinschreibung beachten", german.getString("FindDialog.MatchCase"));
		assertEquals("Weitersuchen", german.getString("FindDialog.FindNext"));
		assertEquals("Arbeitswochen", german.getString("ChangeWorkingTimeDialogBox.WorkWeeksTab"));
		assertEquals("Seite einrichten", german.getString("PageSetupDialog.Title"));
		assertEquals("Vorgänger", german.getString("TaskInspector.Predecessors"));
		assertEquals("Basisplan# Dauer", german.getString("Field.baseline#Duration"));
	}
}
