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
package com.microproject.ui.view.spreadsheet.time;

import static com.microproject.view.configuration.SpreadSheetCategories.timeSpreadsheetCategory;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.Money;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.Field;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.SwingDispatchExtension;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;

/** Time-phased cells of the Task Usage and Resource Usage views read typed values like the sheet cells. */
@ExtendWith(SwingDispatchExtension.class)
class TimeSpreadSheetWorkEditingTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void materialWorkIsAQuantity(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, true, "Field.work", null);

		assertEquals(3L, millis(type(f, "3")));
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void retypingTheShownMaterialTextKeepsTheValue(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, true, "Field.work", null);
		long before = millis(value(f));

		assertEquals(before, millis(type(f, null)));
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void bareWorkUsesTheProjectsWorkUnit(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, false, "Field.work",
			new DurationDefaults(480.0D, 2400.0D, 20.0D, TimeUnit.DAYS, TimeUnit.DAYS));

		assertEquals(3L * 8L * HOUR, millis(type(f, "3")));
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void bareWorkIsHoursWithTheDefaultUnit(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, false, "Field.work", null);

		assertEquals(3L * HOUR, millis(type(f, "3")));
	}

	@Test
	void costCellsStayReadOnly() throws Exception {
		for (boolean taskUsage : new boolean[] { true, false })
			for (String id : List.of("Field.cost", "Field.actualCost"))
				assertFalse(fixture(taskUsage, false, id, null).editable, id);
	}

	private static long millis(Object value) {
		return value == null ? 0L : Duration.millis(((Duration) value).getEncodedMillis());
	}

	private static Object value(Fixture f) throws Exception {
		final Object[] result = new Object[1];
		SwingUtilities.invokeAndWait(() -> result[0] = f.sheet.getModel().getValueAt(f.row, f.column));
		return result[0];
	}

	/** Types into the real cell editor; a null text retypes what the editor already shows. */
	private static Object type(Fixture f, String text) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(f.sheet.editCellAt(f.row, f.sheet.convertColumnIndexToView(f.column), new MouseEvent(f.sheet, MouseEvent.MOUSE_CLICKED,
				System.currentTimeMillis(), 0, 0, 0, 2, false)), "editable");
			JTextField editor = (JTextField) f.sheet.getEditorComponent();
			String typed = text == null ? editor.getText() : text;
			editor.setText("");
			editor.setText(typed);
			assertTrue(f.sheet.getCellEditor().stopCellEditing());
		});
		return value(f);
	}

	private static Fixture fixture(boolean taskUsage, boolean material, String fieldId, DurationDefaults defaults)
			throws Exception {
		final Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("usage edit", undo);
			var project = Project.createProject(pool, undo);
			project.initialize(false, false);
			if (defaults != null)
				project.setDurationDefaults(defaults);
			project.setStart(MONDAY + 8 * HOUR);
			project.setStartConstraint(MONDAY + 8 * HOUR);
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setDuration(16 * HOUR);
			Resource resource = pool.createScriptedResource();
			if (material)
				resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
			Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L,
				project);
			if (material)
				assignment.setWork(16L, null);
			project.recalculate();
			var reference = taskUsage ? NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel())
				: NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel());
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference,
				taskUsage ? "TaskUsageDetail" : "ResourceUsageDetail", null);
			cache.update();
			var sheet = new TimeSpreadSheet(project);
			sheet.setSpreadSheetCategory(timeSpreadsheetCategory);
			sheet.setCache(cache, new ArrayList<>(List.of(Configuration.getFieldFromId(fieldId))),
				SpreadSheetFieldArray.getConfiguredFromId(timeSpreadsheetCategory, "Spreadsheet.TaskUsage.default").getCellStyle(), null);
			sheet.setCoord(new CoordinatesConverter(project));
			sheet.createDefaultColumnsFromModel();
			var model = (TimeSpreadSheetModel) sheet.getModel();
			for (int row = 0; row < model.getRowCount(); row++) {
				if (model.getNode(row).getNode().getImpl() != assignment)
					continue;
				for (int column = 1; column < model.getColumnCount(); column++) {
					Object value = model.getValueAt(row, column);
					boolean filled = value instanceof Duration duration ? Duration.millis(duration.getEncodedMillis()) != 0L
						: value instanceof Money money ? money.doubleValue() != 0D
						: value instanceof Number number && number.doubleValue() != 0D;
					if (filled) {
						result[0] = new Fixture(sheet, row, column, model.isCellEditable(row, column));
						return;
					}
				}
				result[0] = new Fixture(sheet, row, 1, model.isCellEditable(row, 1));
				return;
			}
			throw new AssertionError("no assignment row");
		});
		return result[0];
	}

	private record Fixture(TimeSpreadSheet sheet, int row, int column, boolean editable) {
	}
}
