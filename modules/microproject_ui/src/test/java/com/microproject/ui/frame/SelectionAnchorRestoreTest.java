/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Shift+click must keep extending from the task the user started with after the selection is put back (#2980). */
class SelectionAnchorRestoreTest {
	private Project project;
	private SpreadSheet sheet;

	@Test
	void undoingAFillColorKeepsTheFirstTaskAsTheAnchor() throws Exception {
		withTasks(() -> {
			click("A", false);
			click("B", true);
			List<Task> targets = List.of(task("A"), task("B"));
			project.getUndoController().clear();
			assertEquals(2, TaskFormatPainterService.applyChange(project, targets,
				format -> format.withBackground(0xFFEE00), project.getUndoController()).size());
			assertEquals(List.of("A", "B"), selected());
			project.getUndoController().undo();
			assertEquals(List.of("A", "B"), selected());
			click("B", true);
			assertEquals(List.of("A", "B"), selected());
		});
	}

	@Test
	void repeatedShiftClicksExtendFromTheFirstClickedTask() throws Exception {
		withTasks(() -> {
			click("A", false);
			click("B", true);
			click("C", true);
			assertEquals(List.of("A", "B", "C"), selected());
			click("B", true);
			assertEquals(List.of("A", "B"), selected());
		});
	}

	@Test
	void theAnchorFollowsItsTaskWhenRowsMove() throws Exception {
		withTasks(() -> {
			click("B", false);
			click("A", true);
			sheet.moveSelectedTaskRows(1);
			assertEquals(List.of("C", "A", "B"), order());
			assertEquals(List.of("A", "B"), selected());
			click("C", true);
			assertEquals(List.of("C", "A", "B"), selected(), "the anchor must still be task B");
		});
	}

	@Test
	void theFirstRowBecomesTheAnchorWhenTheAnchorTaskIsNotSelectedAgain() throws Exception {
		withTasks(() -> {
			click("C", false);
			click("A", true);
			sheet.restoreTaskRowSelection(List.of(node("A"), node("B")));
			click("C", true);
			assertEquals(List.of("A", "B", "C"), selected());
		});
	}

	private void withTasks(Runnable body) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			project = Project.createProject(ResourcePool.createRourcePool("selection-anchor", undo), undo);
			project.initialize(false, false);
			for (String name : List.of("A", "B", "C")) {
				NormalTask task = project.createScriptedTask();
				task.setName(name);
			}
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			try {
				var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "selection-anchor", null);
				cache.update();
				sheet = new SpreadSheet();
				sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
				SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
					"Spreadsheet.Task.entry", true);
				// The look and feel's own mouse handler needs a display; the sheet's gesture handling does not.
				for (var listener : sheet.getMouseListeners())
					if (listener.getClass().getName().contains("TableUI"))
						sheet.removeMouseListener(listener);
				body.run();
			} finally {
				reference.close();
			}
		});
	}

	/** A whole left click, as the table receives it: press, release, clicked. */
	private void click(String name, boolean shift) {
		int row = sheet.taskNodeToViewRow(node(name));
		assertTrue(row >= 0, name);
		Rectangle cell = sheet.getCellRect(row, sheet.getColumnCount() - 1, true);
		int modifier = shift ? MouseEvent.SHIFT_DOWN_MASK : 0;
		for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED })
			sheet.dispatchEvent(new MouseEvent(sheet, id, System.currentTimeMillis(),
				modifier | (id == MouseEvent.MOUSE_PRESSED ? MouseEvent.BUTTON1_DOWN_MASK : 0),
				cell.x + cell.width / 2, cell.y + cell.height / 2, 1, false, MouseEvent.BUTTON1));
	}

	private List<String> selected() {
		return Arrays.stream(sheet.getSelectedRows()).mapToObj(sheet::getNodeAtViewRow).map(Node::getImpl)
			.map(impl -> ((Task) impl).getName()).toList();
	}

	private List<String> order() {
		List<String> names = new ArrayList<>();
		for (int row = 0; row < sheet.getRowCount(); row++)
			if (sheet.getNodeAtViewRow(row) instanceof Node node && node.getImpl() instanceof Task task)
				names.add(task.getName());
		return names;
	}

	private Task task(String name) {
		return (Task) node(name).getImpl();
	}

	private Node node(String name) {
		for (int row = 0; row < sheet.getRowCount(); row++)
			if (sheet.getNodeAtViewRow(row) instanceof Node node && node.getImpl() instanceof Task task
					&& name.equals(task.getName()))
				return node;
		throw new AssertionError("no task " + name);
	}
}
