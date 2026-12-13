/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.KeyboardFocusManager;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.JFrame;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.schedule.SchedulingType;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.node.Node;
import com.microproject.model.assignment.Assignment;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/** GUI-NC-12: visible task-name text editing must only change the targeted cell. */
class TaskTextInputGuiAcceptanceTest {
	private JFrame frame;

	@AfterEach
	void closeWindow() throws Exception {
		if (frame != null) {
			SwingUtilities.invokeAndWait(() -> {
				frame.dispose();
				frame = null;
			});
		}
	}

	@ParameterizedTest(name = "task name input [{0}]")
	@NullAndEmptySource
	@ValueSource(strings = { "日本語タスク 長文入力 1234567890" })
	void robotTaskNameInputKeepsTextInTargetCellOnly(String input) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture();
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		activateWindow(fixture);
		clickCell(robot, fixture);
		GuiAcceptanceSupport.await(() -> fixture.sheet.isFocusOwner(), "spreadsheet did not receive focus");

		// Use the same focused-window F2 route as the production shortcut, then commit through the visible editor.
		SwingUtilities.invokeAndWait(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(
				new KeyEvent(fixture.sheet, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_F2, KeyEvent.CHAR_UNDEFINED)));
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 must start task-name editing");
		SwingUtilities.invokeAndWait(() -> {
			JTextComponent editor = (JTextComponent) ((NameCellComponent) fixture.sheet.getEditorComponent()).getTextComponent();
			editor.setText(input == null ? "" : input);
			assertTrue(fixture.sheet.getCellEditor().stopCellEditing(), "task-name editor rejected input");
		});
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "task-name edit did not commit");

		assertEquals(input == null ? "" : input, fixture.task.getName());
		assertEquals("Untouched", fixture.otherTask.getName(), "editing one row must not change its neighbor");
	}

	@Test
	void robotResourceNameInputCreatesAndAssignsAnUnregisteredResource() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture();
		editResourceNames(fixture, "Aiko");
		assertEquals("Aiko", fixture.task.getResourceNames());
		assertEquals(1, fixture.pool.getResourceList().size());
		assertEquals("Aiko", ((Assignment) fixture.task.getAssignments().getFirst()).getResource().getName());
	}

	@Test
	void firstHalfTimeResourcePreservesFixedWork() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture();
		NormalTask task = fixture.task;
		long work = 80L * 3_600_000L;
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		SwingUtilities.invokeAndWait(() -> {
			Project project = task.getProject();
			project.setStart(monday);
			project.setStartConstraint(monday);
			fixture.pool.newResourceInstance().setName("Alpha");
			task.getCurrentSchedule().setStart(monday);
			task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
			task.setEffortDriven(true);
			task.setDuration(Duration.setAsDays(work));
			task.setWork(work);
			project.recalculate();
			assertEquals("", task.getResourceNames());
			assertEquals(work, task.getWork(null));
			assertEquals(work, Duration.millis(task.getDuration()));
		});

		editResourceNames(fixture, "Alpha[50%]");
		SwingUtilities.invokeAndWait(() -> {
			Assignment assignment = (Assignment) task.getAssignments().getFirst();
			assertEquals("Alpha", assignment.getResource().getName());
			assertEquals("Alpha[50%]", fixture.sheet.getValueAt(fixture.taskRow, findResourceNamesColumn(fixture.sheet)));
			assertEquals(0.5D, assignment.getUnits());
			assertEquals(work, task.getWork(null));
			assertEquals(work, assignment.getWork(null));
			assertEquals(160L * 3_600_000L, Duration.millis(task.getDuration()));
			assertEquals(monday, task.getStart());
			assertEquals(java.time.Instant.parse("2030-06-28T17:00:00Z").toEpochMilli(), task.getEnd());
			assertEquals("Untouched", fixture.otherTask.getName());
		});
	}

	private void editResourceNames(Fixture fixture, String input) throws Exception {
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		activateWindow(fixture);
		int resourceNamesColumn = findResourceNamesColumn(fixture.sheet);
		clickCell(robot, fixture, resourceNamesColumn);
		GuiAcceptanceSupport.await(() -> fixture.sheet.isFocusOwner(), "spreadsheet did not receive focus");

		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 must start Resource Names editing");
		SwingUtilities.invokeAndWait(() -> {
			JTextComponent editor = (JTextComponent) fixture.sheet.getEditorComponent();
			assertEquals(fixture.taskRow, fixture.sheet.getEditingRow());
			assertEquals(resourceNamesColumn, fixture.sheet.getEditingColumn());
			editor.setText(input);
			assertTrue(fixture.sheet.getCellEditor().stopCellEditing(), "Resource Names editor rejected the assignment");
		});
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing() && fixture.task.getAssignments().size() == 1,
			"Resource Names input did not create an assignment");
	}

	private void showFixture(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Task text input GUI acceptance");
			JComponent root = frame.getRootPane();
			root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "EditField");
			ActionMap actions = root.getActionMap();
			actions.put("EditField", new AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) { fixture.sheet.editActiveCell(); }
			});
			frame.add(new JScrollPane(fixture.sheet));
			frame.setPreferredSize(new Dimension(900, 420));
			frame.pack();
			frame.setLocationByPlatform(true);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
		});
	}

	private void activateWindow(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocus();
			fixture.sheet.requestFocusInWindow();
		});
	}

	private static void clickCell(Robot robot, Fixture fixture) throws Exception {
		clickCell(robot, fixture, fixture.nameColumn);
	}

	private static void clickCell(Robot robot, Fixture fixture, int column) throws Exception {
		final Rectangle[] cell = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			fixture.sheet.changeSelection(fixture.taskRow, column, false, false);
			Rectangle bounds = fixture.sheet.getCellRect(fixture.taskRow, column, true);
			fixture.sheet.scrollRectToVisible(bounds);
			bounds = bounds.intersection(fixture.sheet.getVisibleRect());
			assertTrue(!bounds.isEmpty(), "target cell is outside the visible sheet");
			Point location = fixture.sheet.getLocationOnScreen();
			cell[0] = new Rectangle(location.x + bounds.x, location.y + bounds.y, bounds.width, bounds.height);
		});
		robot.mouseMove(cell[0].x + cell[0].width / 2, cell[0].y + cell[0].height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static Fixture createFixture() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("gui-text-input-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Original");
		NormalTask otherTask = project.createScriptedTask();
		otherTask.setName("Untouched");
		final Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "gui-text-input-test", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry", true);
			Node taskNode = (Node) cache.getModel().search(task);
			int taskRow = ((SpreadSheetModel) sheet.getModel()).findGraphicNodeRow(cache.getGraphicNode(taskNode));
			int nameColumn = findNameColumn(sheet);
			result[0] = new Fixture(sheet, task, otherTask, resourcePool, taskRow, nameColumn);
		});
		return result[0];
	}

	private static int findNameColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
			Field field = model.getFieldInColumn(modelColumn);
			if (field != null && field.isNameField())
				return sheet.convertColumnIndexToView(modelColumn);
		}
		throw new IllegalArgumentException("Missing task name column");
	}

	private static int findResourceNamesColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
			Field field = model.getFieldInColumn(modelColumn);
			if (field != null && "Field.resourceNames".equals(field.getId()))
				return sheet.convertColumnIndexToView(modelColumn);
		}
		throw new IllegalArgumentException("Missing Resource Names column");
	}

	private record Fixture(SpreadSheet sheet, NormalTask task, NormalTask otherTask, ResourcePool pool, int taskRow, int nameColumn) { }
}
