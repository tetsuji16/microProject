/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseEvent;
import java.time.Instant;

import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.ManualScheduleText;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** How the task sheet shows and edits the text in place of a manual start, finish or duration (#4211). */
class ManualScheduleTextSheetTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final String START = "Field.start";
	private static final String FINISH = "Field.finish";
	private static final String DURATION = "Field.duration";

	private final DataFactoryUndoController undo = new DataFactoryUndoController();
	private NormalTask task;
	private SpreadSheet sheet;
	private int row;

	@BeforeEach
	void openSheet() throws Exception {
		Project project = Project.createProject(ResourcePool.createRourcePool("manual text sheet", undo), undo);
		project.initialize(false, false);
		project.setStartDate(MONDAY);
		task = project.createScriptedTask();
		task.setName("Manual");
		task.setDuration(8 * HOUR);
		project.recalculate();
		task.setManuallyScheduled(true);
		SwingUtilities.invokeAndWait(() -> {
			sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "manual-text-sheet", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			row = ((SpreadSheetModel) sheet.getModel()).findGraphicNodeRow(
				cache.getGraphicNode((Node) cache.getModel().search(task)));
		});
	}

	@Test
	void cellsShowTheTypedTextInPlaceOfTheStandInValue() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String start = shown(START), finish = shown(FINISH), duration = shown(DURATION);
			task.setManualScheduleText(ManualScheduleText.of("after approval", "summer", "about a week"));
			assertEquals("after approval", shown(START));
			assertEquals("summer", shown(FINISH));
			assertEquals("about a week", shown(DURATION));
			// A field left blank by the other program keeps showing the value the schedule uses.
			task.setManualScheduleText(ManualScheduleText.of("after approval", "", ""));
			assertEquals("after approval", shown(START));
			assertEquals(finish, shown(FINISH));
			assertEquals(duration, shown(DURATION));
			task.setManualScheduleText(ManualScheduleText.of("<html><b>bold</b>", null, null));
			assertEquals("<html><b>bold</b>", shown(START));
			assertNull(label(START).getClientProperty(BasicHTML.propertyKey), "text of a file is not markup");
			task.setManualScheduleText(null);
			assertEquals(start, shown(START));
		});
	}

	@Test
	void leavingTheEditorUnchangedKeepsTheText() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ManualScheduleText typed = ManualScheduleText.of("a", "b", "c");
			task.setManualScheduleText(typed);
			for (String field : new String[] { START, FINISH, DURATION }) {
				edit(field, null);
				assertEquals(typed, task.getManualScheduleText(), field);
				assertFalse(undo.canUndo());
			}
		});
	}

	@Test
	void typingTheStandInDateReplacesTheText() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String date = shown(START);
			task.setManualScheduleText(ManualScheduleText.of("a", "b", "c"));
			edit(START, date);
			assertEquals(ManualScheduleText.of(null, "b", "c"), task.getManualScheduleText());
			assertEquals(date, shown(START));
			assertEquals(MONDAY, task.getStart());
			undo.undo();
			assertEquals("a", shown(START));
		});
	}

	@Test
	void typingTheStandInDurationReplacesTheText() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String duration = shown(DURATION);
			task.setManualScheduleText(ManualScheduleText.of("a", "b", "c"));
			edit(DURATION, duration);
			assertEquals(ManualScheduleText.of("a", "b", null), task.getManualScheduleText());
			assertEquals(duration, shown(DURATION));
			undo.undo();
			assertEquals("c", shown(DURATION));
		});
	}

	@Test
	void anotherDateReplacesTheTextOfItsFieldOnly() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			String date = shown(START);
			task.setManualScheduleText(ManualScheduleText.of("", "summer", ""));
			task.setManualDates(MONDAY + 24 * HOUR, MONDAY + 33 * HOUR);
			assertNotEquals("summer", shown(FINISH), "a moved bar has real dates");
			task.setManualScheduleText(ManualScheduleText.of("", "summer", ""));
			edit(START, date);
			assertEquals(MONDAY, task.getStart());
			assertEquals("summer", shown(FINISH));
			assertEquals(date, shown(START));
		});
	}

	private void edit(String fieldId, String text) {
		int column = column(fieldId);
		sheet.changeSelection(row, column, false, false);
		assertTrue(sheet.editCellAt(row, column,
			new MouseEvent(sheet, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 0, 0, 2, false)));
		if (text != null) {
			JTextField editor = sheet.getEditorComponent() instanceof DateEditor.ExtDateField date
				? date.getTextField() : (JTextField) sheet.getEditorComponent();
			editor.setText("");
			editor.setText(text.substring(0, 1));
			editor.setText(text);
		}
		assertTrue(sheet.getCellEditor().stopCellEditing());
		assertNull(sheet.getLastException());
	}

	private String shown(String fieldId) {
		return label(fieldId).getText();
	}

	private JLabel label(String fieldId) {
		int column = column(fieldId);
		return (JLabel) sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column);
	}

	private int column(String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			var field = model.getFieldInColumn(sheet.convertColumnIndexToModel(column));
			if (field != null && fieldId.equals(field.getId())) return column;
		}
		throw new AssertionError(fieldId);
	}
}
