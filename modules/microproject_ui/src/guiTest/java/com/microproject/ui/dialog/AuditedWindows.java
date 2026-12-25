/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.Window;
import java.util.List;
import java.util.function.Supplier;

import com.microproject.configuration.FieldDictionary;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogBox;
import com.microproject.ui.dialog.options.CalendarDialogBox;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.undo.DataFactoryUndoController;

/** The windows that every cross-window test opens, so that the tests cannot disagree about which ones exist. */
final class AuditedWindows {
	private AuditedWindows() {
	}

	static List<WindowCase> of(MainRibbonFrame owner, GraphicManager manager, Project project, NormalTask task,
			Resource resource, List<com.microproject.node.Node> taskNodes, DataFactoryUndoController undo) {
		return List.of(
			new WindowCase("about", Contract.FIXED_FORM, () -> AboutDialog.getInstance(owner)),
			new WindowCase("help", Contract.FIXED_FORM, () -> HelpDialog.getInstance(owner)),
			new WindowCase("project-dialog", Contract.RESIZABLE, () -> ProjectDialog.getInstance(owner,
				new ProjectDialog.Form())),
			new WindowCase("project-information", Contract.RESIZABLE,
				() -> ProjectInformationDialog.getInstance(owner, project)),
			new WindowCase("status-date", Contract.FIXED_FORM, () -> StatusDateDialog.getInstance(owner, project)),
			new WindowCase("baseline", Contract.FIXED_FORM,
				() -> BaselineDialog.getInstance(owner, new BaselineDialog.Form(), false, true)),
			new WindowCase("update-project", Contract.FIXED_FORM, () -> UpdateProjectDialogBox.getInstance(owner,
				new UpdateProjectDialogBox.Form(), true)),
			new WindowCase("recurring-task", Contract.FIXED_FORM,
				() -> RecurringTaskDialog.getInstance(owner, project)),
			new WindowCase("update-task", Contract.FIXED_FORM, () -> UpdateTaskDialog.getInstance(owner, taskNodes)),
			new WindowCase("task-information", Contract.RESIZABLE,
				() -> TaskInformationDialog.getInstance(owner, task, false)),
			new WindowCase("resource-information", Contract.RESIZABLE,
				() -> ResourceInformationDialog.getInstance(owner, resource)),
			new WindowCase("resource-leveling", Contract.RESIZABLE,
				() -> ResourceLevelingDialogBox.getInstance(owner, project)),
			new WindowCase("field-alias", Contract.FIXED_FORM, () -> FieldAliasDialog.getInstance(owner,
				FieldDictionary.getInstance().getFieldFromId("Field.name"))),
			new WindowCase("calendar-options", Contract.FIXED_FORM,
				() -> CalendarDialogBox.getInstance(owner, CalendarOption.getInstance())),
			new WindowCase("change-working-time", Contract.RESIZABLE,
				() -> ChangeWorkingTimeDialogBox.getInstance(owner, project,
					(WorkingCalendar) project.getWorkCalendar(), null, false, undo)),
			new WindowCase("team-planner", Contract.RESIZABLE, () -> TeamPlannerDialogBox.getInstance(owner, project)),
			new WindowCase("calendar-view", Contract.RESIZABLE, () -> new CalendarViewDialogBox(owner, project)),
			new WindowCase("timeline", Contract.RESIZABLE, () -> new TimelineDialogBox(owner, project)),
			new WindowCase("custom-fields", Contract.RESIZABLE,
				() -> new CustomFieldsDialogBox(owner, project, List.of(task))),
			new WindowCase("custom-report", Contract.RESIZABLE, () -> new CustomReportDialogBox(owner, project)),
			new WindowCase("locale", Contract.RESIZABLE, () -> LocaleDialog.getInstance(manager)));
	}

	/** A dialog a cross-window test opens, named after the window it represents in the #863 inventory. */
	record WindowCase(String name, Contract contract, Supplier<Window> factory) {
	}

	/**
	 * The size contract the #863 inventory assigns to a window: a bounded form keeps
	 * its packed size, a window with a data view or canvas may be resized.
	 */
	enum Contract {
		FIXED_FORM,
		RESIZABLE
	}
}
