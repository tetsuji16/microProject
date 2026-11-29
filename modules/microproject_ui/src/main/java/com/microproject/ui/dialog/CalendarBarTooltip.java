/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.util.Date;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSpecificFields;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.util.DateTime;

/** Builds the ScreenTip shown when the pointer rests on a Calendar view task bar. */
final class CalendarBarTooltip {
	private static final String NO_RESOURCES = "-";

	private CalendarBarTooltip() { }

	/** The tooltip for a task, with privacy masking applied to its name and resources. */
	static String forTask(Task task) {
		java.text.DateFormat format = DateTime.utcDateFormatInstance();
		String resources = task instanceof TaskSpecificFields fields
			? PrivacyDisplayMode.resourceNames(task.getProject(), fields.getResourceNames()) : null;
		return html(PrivacyDisplayMode.taskName(task),
			format.format(new Date(task.getStart())), format.format(new Date(task.getEnd())),
			Math.round(task.getPercentComplete() * 100) + "%", resources);
	}

	/** HTML text for the given values; every value is escaped, and empty resources show a dash. */
	static String html(String name, String start, String finish, String percent, String resources) {
		String names = resources == null || resources.isBlank() ? NO_RESOURCES : resources;
		return "<html><b>" + escape(name) + "</b><br>"
			+ escape(start) + " → " + escape(finish) + "<br>"
			+ escape(Messages.getString("Field.percentComplete")) + ": " + escape(percent) + "<br>"
			+ escape(Messages.getString("Field.resourceNames")) + ": " + escape(names) + "</html>";
	}

	private static String escape(String value) {
		if (value == null) return "";
		return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
