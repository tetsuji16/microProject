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
package com.microproject.ui.view.spreadsheet.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Component;
import java.util.Locale;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.Field;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Task-sheet duration and work cells are drawn with the owning project's day length and units (issue #1845). */
class SimpleRendererProjectDurationDefaultsTest {
	private static final long TWELVE_HOURS = 12L * 60L * 60L * 1000L;
	private static final DurationDefaults SIX_HOUR_DAY_IN_HOURS = new DurationDefaults(360.0D, 1800.0D, 20.0D,
		TimeUnit.HOURS, TimeUnit.HOURS);
	private static final DurationDefaults SIX_HOUR_DAY_WORK_IN_DAYS = new DurationDefaults(360.0D, 1800.0D, 20.0D,
		TimeUnit.HOURS, TimeUnit.DAYS);

	@Test
	void durationCellMatchesTheEditorSeedOnASixHourDayProject() throws Exception {
		Fixture fixture = fixture(SIX_HOUR_DAY_IN_HOURS, false, "Spreadsheet.Task.entry");
		String rendered = renderedText(fixture, "Field.duration");
		assertEquals(shown("12 hours"), rendered,
			"a 12-hour duration on a 6-hour-day project must not be drawn with the 8-hour application day");
		assertEquals(fixture.field("Field.duration").getText(fixture.task, fixture.model().getFieldContext()), rendered,
			"the drawn duration must equal the text the cell editor is seeded with");
	}

	@Test
	void remainingDurationCellUsesTheProjectDurationDefaults() throws Exception {
		Fixture fixture = fixture(SIX_HOUR_DAY_IN_HOURS, false, "Spreadsheet.Task.tracking");
		Duration value = (Duration) fixture.value("Field.remainingDuration");
		String projectText = DurationFormat.getProjectInstance().format(value, SIX_HOUR_DAY_IN_HOURS);
		assertNotEquals(DurationFormat.getProjectInstance().format(value, null), projectText,
			"the fixture must distinguish the project and application day lengths");
		assertEquals(shown("12 hours"), projectText);
		assertEquals(projectText, renderedText(fixture, "Field.remainingDuration"));
	}

	@Test
	void workCellUsesTheProjectDurationDefaults() throws Exception {
		Fixture fixture = fixture(SIX_HOUR_DAY_WORK_IN_DAYS, true, "Spreadsheet.Task.summary");
		Duration value = (Duration) fixture.value("Field.work");
		assertEquals(TWELVE_HOURS, Duration.millis(value.getEncodedMillis()));
		DurationFormat workFormat = (DurationFormat) DurationFormat.getWorkInstance();
		String projectText = workFormat.format(value, SIX_HOUR_DAY_WORK_IN_DAYS);
		assertNotEquals(workFormat.format(value, null), projectText,
			"the fixture must distinguish the project work unit and day length from the application ones");
		assertEquals(projectText, renderedText(fixture, "Field.work"));
	}

	@Test
	void eightHourDayProjectKeepsItsDurationAndWorkText() throws Exception {
		Fixture entry = fixture(DurationDefaults.PRODUCT_DEFAULTS, true, "Spreadsheet.Task.summary");
		assertEquals(shown("1.5 days"), renderedText(entry, "Field.duration"));
		Duration work = (Duration) entry.value("Field.work");
		assertEquals(((DurationFormat) DurationFormat.getWorkInstance()).format(work, null),
			renderedText(entry, "Field.work"));
		Fixture tracking = fixture(DurationDefaults.PRODUCT_DEFAULTS, false, "Spreadsheet.Task.tracking");
		assertEquals(shown("1.5 days"), renderedText(tracking, "Field.remainingDuration"));
	}

	private static String shown(String english) {
		if (!"ja".equals(Locale.getDefault().getLanguage()))
			return english;
		return english.replaceFirst(" days?$", " 日").replaceFirst(" hours?$", " 時間");
	}

	private static Fixture fixture(DurationDefaults defaults, boolean assigned, String spreadsheetId) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("renderer-duration-defaults", undo), undo);
		project.setDurationDefaults(defaults);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Twelve hours");
		// Twelve working hours, entered in the project's duration-entry unit.
		task.setDuration(defaults.durationEnteredIn() == TimeUnit.HOURS
			? Duration.getInstance(12.0D, TimeUnit.HOURS, defaults)
			: Duration.getInstance(12.0D * 60.0D / defaults.minutesPerDay(), TimeUnit.DAYS, defaults));
		if (assigned) {
			Resource resource = project.getResourcePool().newResourceInstance();
			resource.setName("Worker");
			AssignmentService.getInstance().newAssignment(task, resource, 1.0, 0L, null);
			project.recalculate();
		}
		Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()),
				"renderer-duration-defaults", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				spreadsheetId, true);
			((SpreadSheetModel) sheet.getModel()).getFieldContext()
				.setDurationDefaultsResolver(project::getDurationDefaults);
			Node node = (Node) cache.getModel().search(task);
			int row = ((SpreadSheetModel) sheet.getModel()).findGraphicNodeRow(cache.getGraphicNode(node));
			result[0] = new Fixture(sheet, task, row);
		});
		return result[0];
	}

	private static String renderedText(Fixture fixture, String fieldId) throws Exception {
		String[] text = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			int column = fixture.column(fieldId);
			Component rendered = fixture.sheet.prepareRenderer(fixture.sheet.getCellRenderer(fixture.row, column),
				fixture.row, column);
			text[0] = ((JLabel) rendered).getText();
		});
		return text[0];
	}

	private record Fixture(SpreadSheet sheet, NormalTask task, int row) {
		SpreadSheetModel model() {
			return (SpreadSheetModel) sheet.getModel();
		}

		Field field(String fieldId) {
			return model().getFieldInColumn(sheet.convertColumnIndexToModel(column(fieldId)));
		}

		Object value(String fieldId) {
			return sheet.getValueAt(row, column(fieldId));
		}

		int column(String fieldId) {
			SpreadSheetModel model = model();
			for (int column = 0; column < model.getColumnCount(); column++) {
				Field field = model.getFieldInColumn(column);
				if (field != null && fieldId.equals(field.getId()))
					return sheet.convertColumnIndexToView(column);
			}
			throw new IllegalArgumentException("Missing field: " + fieldId);
		}
	}
}
