/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;

import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.util.Alert;

/** Use the same model edit and undo path as typing an actual finish in the task sheet. */
public final class CcpmCompletion {
	private CcpmCompletion() { }

	public static boolean today(SpreadSheet sheet) {
		return on(sheet, LocalDate.now());
	}

	/** {@link #today} with the day passed in. */
	static boolean on(SpreadSheet sheet, LocalDate day) {
		if (sheet == null || !(sheet.getModel() instanceof SpreadSheetModel model)) return false;
		if (sheet.isEditing() && !sheet.getCellEditor().stopCellEditing()) return false;
		if (sheet.getSelectedRowCount() != 1 || model.isReadOnly()) return false;
		int viewRow = sheet.getSelectedRow();
		var node = sheet.getNodeAtViewRow(viewRow);
		if (node == null || !(node.getImpl() instanceof Task task) || task.isSummary()
				|| task.isReadOnly() || task.getProject() == null || task.getProject().isReadOnly()
				|| task.getActualFinish() != 0L) return false;
		int row = sheet.convertRowIndexToModel(viewRow);
		for (int col = 1; col < model.getColumnCount(); col++) {
			var field = model.getFieldInColumn(col);
			if (field == null || !"Field.actualFinish".equals(field.getId())) continue;
			if (!model.isCellEditable(row, col)) return false;
			var endTime = task.getProject().getDefaultFinishTime();
			if (endTime == null) {
				var calendar = task.getProject().getCalendarOption();
				endTime = com.microproject.options.CalendarOption.timeOfDay(calendar.getDefaultEndTime(), calendar.getDefaultEndHour());
			}
			var finish = day.atTime(endTime);
			// A refused finish is explained like a refused entry in the sheet.
			Object value = Date.from(finish.toInstant(ZoneOffset.UTC));
			int modelColumn = col;
			return sheet.reportCellWrite(() -> {
				model.setValueAt(value, row, modelColumn);
				return true;
			}, error -> Alert.error(error.getMessage(), sheet)) && task.getActualFinish() != 0L;
		}
		return false;
	}
}
