/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import com.microproject.util.MarkupEscape;
import java.util.Date;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSpecificFields;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.util.DateTime;

/**
 * Builds the ScreenTip that shows a task's details when the pointer rests on one of its bars.
 * The Gantt chart and the Calendar view both show this ScreenTip, so both read this one
 * implementation instead of formatting the same values in two places.
 */
public final class TaskBarScreenTip {
	private static final String NO_RESOURCES = "-";

	private TaskBarScreenTip() { }

	/** The ScreenTip for a task, with privacy masking applied to its name and resources. */
	public static String forTask(Task task) {
		java.text.DateFormat format = DateTime.utcShortDateFormatInstance();
		String resources = task instanceof TaskSpecificFields fields
			? PrivacyDisplayMode.resourceNames(task.getProject(), fields.getResourceNames()) : null;
		return html(PrivacyDisplayMode.taskName(task),
			format.format(new Date(task.getStart())), format.format(new Date(task.getEnd())),
			Math.round(task.getPercentComplete() * 100) + "%", resources);
	}

	/** HTML text for the given values; every value is escaped, and empty resources show a dash. */
	public static String html(String name, String start, String finish, String percent, String resources) {
		String names = resources == null || resources.isBlank() ? NO_RESOURCES : resources;
		return "<html><b>" + MarkupEscape.escapeHtml(name) + "</b><br>"
			+ MarkupEscape.escapeHtml(start) + " → " + MarkupEscape.escapeHtml(finish) + "<br>"
			+ MarkupEscape.escapeHtml(Messages.getString("Field.percentComplete")) + ": " + MarkupEscape.escapeHtml(percent) + "<br>"
			+ MarkupEscape.escapeHtml(Messages.getString("Field.resourceNames")) + ": " + MarkupEscape.escapeHtml(names) + "</html>";
	}
}
