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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.configuration.Configuration;
import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.testsupport.SwingDispatchExtension;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiDispatch;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** A time-phased cell of a usage view opens an editor only when typing there changes its value (#3209). */
@ExtendWith(SwingDispatchExtension.class)
class TimeSpreadSheetCellEditabilityTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();

	private static final Set<String> TIME_PHASED_INPUT = Set.of("Field.work", "Field.actualWork");

	/** Every assignment field: the Add Details catalog of both usage views. */
	static Stream<Arguments> cells() {
		Configuration.getInstance();
		List<String> ids = FieldDictionary.getInstance().getAssignmentFields().stream().map(Field::getId).toList();
		return Stream.of("task:assignment", "task:parent", "task:summary", "task:blank",
				"resource:assignment", "resource:parent")
			.flatMap(row -> ids.stream().map(id -> Arguments.of(row, id)));
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("cells")
	void editorOpensExactlyWhenTypingTakesEffect(String row, String fieldId) throws Exception {
		final String[] outcome = new String[1];
		SwingUtilities.invokeAndWait(() -> outcome[0] = typeInto(row, fieldId));

		// Summary and resource totals are not typed in, and a blank row holds nothing.
		boolean expected = TIME_PHASED_INPUT.contains(fieldId)
			&& (row.endsWith(":assignment") || row.equals("task:parent"));
		assertEquals(expected ? "applied" : "read-only", outcome[0]);
	}

	/**
	 * A project without a start recalculates later. The application does that on the thread that owns the sheet;
	 * on any other thread the sheet's date columns are rebuilt while they are being read (#3527).
	 */
	@Test
	void deferredProjectWorkStaysOnTheThreadThatOwnsTheSheet() throws Exception {
		var onSwingThread = new CompletableFuture<Boolean>();
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("deferred work", undo), undo);
			project.initialize(false, false);
			// Queued behind what initialize deferred, on the same dispatcher.
			UiDispatch.invokeLater(() -> onSwingThread.complete(SwingUtilities.isEventDispatchThread()));
		});

		assertTrue(onSwingThread.get(60, TimeUnit.SECONDS), "deferred project work must run on the Swing thread");
	}

	private static String typeInto(String rowSpec, String fieldId) {
		boolean taskUsage = rowSpec.startsWith("task:");
		String rowKind = rowSpec.substring(rowSpec.indexOf(':') + 1);
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("usage cells", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(MONDAY + 8 * HOUR);
		project.setStartConstraint(MONDAY + 8 * HOUR);
		Node summaryNode = rowKind.equals("summary") ? project.createLocalTaskNode(null) : null;
		NormalTask task = (NormalTask) project.createLocalTaskNode(summaryNode).getImpl();
		task.setDuration(16 * HOUR);
		Resource resource = pool.createScriptedResource();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project);
		if (rowKind.equals("blank"))
			project.getTaskModel().add((Node) project.getTaskModel().getHierarchy().getRoot(),
				NodeFactory.getInstance().createVoidNode(), NodeModel.SILENT);
		project.recalculate();
		var reference = taskUsage ? NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel())
			: NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel());
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference,
			taskUsage ? "TaskUsageDetail" : "ResourceUsageDetail", null);
		cache.update();
		var sheet = new TimeSpreadSheet(project);
		sheet.setSpreadSheetCategory(timeSpreadsheetCategory);
		var style = SpreadSheetFieldArray.getConfiguredFromId(timeSpreadsheetCategory, "Spreadsheet.TaskUsage.default")
			.getCellStyle();
		sheet.setCache(cache, new ArrayList<>(List.of(Configuration.getFieldFromId(fieldId))), style, null);
		sheet.setCoord(new CoordinatesConverter(project));
		sheet.createDefaultColumnsFromModel();
		var model = (TimeSpreadSheetModel) sheet.getModel();
		Object wanted = switch (rowKind) {
			case "assignment", "blank" -> assignment;
			case "summary" -> summaryNode.getImpl();
			default -> taskUsage ? task : resource;
		};
		int row = 0;
		while (model.getNode(row).getNode().getImpl() != wanted)
			row++;
		// The first column in which the assignment has work.
		var work = Configuration.getFieldFromId("Field.work");
		int column = 1;
		model.setFieldArray(new ArrayList<>(List.of(work)));
		while (millis(model.getValueAt(row, column)) == 0L)
			column++;
		model.setFieldArray(new ArrayList<>(List.of(Configuration.getFieldFromId(fieldId))));
		if (rowKind.equals("blank")) {
			row = 0;
			while (!model.getNode(row).isVoid())
				row++;
		}

		boolean editable = model.isCellEditable(row, column);
		int viewColumn = sheet.convertColumnIndexToView(column);
		String before = String.valueOf(model.getValueAt(row, column));
		boolean opened = sheet.editCellAt(row, viewColumn, new MouseEvent(sheet, MouseEvent.MOUSE_CLICKED,
			System.currentTimeMillis(), 0, 0, 0, 2, false));
		if (opened) {
			((JTextField) sheet.getEditorComponent()).setText("3");
			sheet.getCellEditor().stopCellEditing();
		}
		boolean changed = !before.equals(String.valueOf(model.getValueAt(row, column)));
		if (editable && opened && changed)
			return "applied";
		if (!editable && !opened && !changed)
			return "read-only";
		return "editable=" + editable + " opened=" + opened + " changed=" + changed;
	}

	private static long millis(Object value) {
		return value == null ? 0L : Duration.millis(((Duration) value).getEncodedMillis());
	}
}
