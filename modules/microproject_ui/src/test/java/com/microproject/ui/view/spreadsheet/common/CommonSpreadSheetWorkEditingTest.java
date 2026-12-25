/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.Work;
import com.microproject.field.Field;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.options.CalendarOption;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.editor.SimpleEditor;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** A bare number typed into a work cell is in the project's work unit, not the duration unit (#3193). */
class CommonSpreadSheetWorkEditingTest {
	private static final long HOUR = 60L * 60L * 1000L;

	@ParameterizedTest(name = "{0} {1} {2}")
	@CsvSource({
		"task,Field.work,3,3", "task,Field.remainingWork,3,3", "task,Field.actualWork,3,3",
		"assignment,Field.work,3,3", "assignment,Field.remainingWork,3,3", "assignment,Field.actualWork,3,3",
		"task,Field.work,3d,24", "task,Field.remainingWork,3d,24", "assignment,Field.work,3d,24" })
	void typedWorkCommits(String row, String fieldId, String text, long hours) throws Exception {
		Fixture fixture = createFixture(false, row.equals("assignment"));

		type(fixture, fieldId, text);

		long actual = switch (fieldId) {
			case "Field.work" -> fixture.assignment.getWork(null);
			case "Field.remainingWork" -> fixture.assignment.getRemainingWork();
			default -> fixture.assignment.getActualWork(null);
		};
		assertEquals(hours * HOUR, Duration.millis(actual));
	}

	@Test
	void typedMaterialWorkStaysAPlainQuantity() throws Exception {
		Fixture fixture = createFixture(true, true);

		type(fixture, "Field.work", "3");

		assertEquals(3L, Duration.millis(fixture.assignment.getWork(null)));
	}

	/** The time-phased cells of the usage views are not backed by a SpreadSheetModel. */
	@Test
	void timePhasedWorkCellReadsABareNumberAsWorkUnits() throws Exception {
		final Object[] result = new Object[1];
		SwingUtilities.invokeAndWait(() -> {
			JTable table = new JTable(new DefaultTableModel(1, 1));
			SimpleEditor editor = new SimpleEditor(Work.class);
			JTextField component = (JTextField) editor.getTableCellEditorComponent(table, new Work(8L * HOUR), true, 0, 0);
			component.setText("3");
			result[0] = editor.getCellEditorValue();
		});

		assertEquals(3L * HOUR, Duration.millis(((Duration) result[0]).getEncodedMillis()));
	}

	private static void type(Fixture fixture, String fieldId, String text) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheetModel model = (SpreadSheetModel) fixture.sheet.getModel();
			int column = -1;
			for (int candidate = 0; candidate < model.getColumnCount(); candidate++) {
				Field field = model.getFieldInColumn(candidate);
				if (field != null && fieldId.equals(field.getId()))
					column = fixture.sheet.convertColumnIndexToView(candidate);
			}
			assertTrue(column >= 0, fieldId);
			fixture.sheet.changeSelection(fixture.row, column, false, false);
			assertTrue(fixture.sheet.editCellAt(fixture.row, column, new MouseEvent(fixture.sheet,
				MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 0, 0, 2, false)), "editable");
			((JTextField) fixture.sheet.getEditorComponent()).setText(text);
			assertTrue(fixture.sheet.getCellEditor().stopCellEditing());
		});
		assertTrue(fixture.sheet.getLastException() == null);
	}

	private static Fixture createFixture(boolean material, boolean assignmentRow) throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("work-edit-test", undoController);
		Project project = Project.createProject(pool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		project.connectTask(task);
		ResourceImpl resource = pool.newResourceInstance();
		if (material)
			resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L,
			CommonSpreadSheetWorkEditingTest.class);
		task.setStart(project.getStartDate());
		task.setDuration(10L * CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();

		final Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "work-edit-test", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			ArrayList<Field> fields = new ArrayList<>();
			for (String id : List.of("Field.name", "Field.work", "Field.actualWork", "Field.remainingWork"))
				fields.add(Configuration.getFieldFromId(id));
			sheet.setFieldArray(fields);
			Node node = (Node) cache.getModel().search(assignmentRow ? assignment : task);
			assertNotNull(node, "row node");
			int row = ((SpreadSheetModel) sheet.getModel()).findGraphicNodeRow(cache.getGraphicNode(node));
			assertTrue(row >= 0, "visible row");
			result[0] = new Fixture(sheet, assignment, row);
		});
		return result[0];
	}

	private record Fixture(SpreadSheet sheet, Assignment assignment, int row) {
	}
}
