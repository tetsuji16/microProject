/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.undo.DataFactoryUndoController;

class CcpmTrendGuiAcceptanceTest {
	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window window : Window.getWindows()) window.dispose();
		});
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.DIALOG_ROW_JUMP)
	void planViewsAreReadWithMouseAndKeyboardWithoutEditingTheDocument() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		var service = new CriticalChainService();
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		boolean undo = project.getUndoController().canUndo();

		List<List<Long>> selections = new CopyOnWriteArrayList<>();
		SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(null, project,
			CriticalChainStatusDialogBox.Surface.BUFFER_STATUS, selections::add));
		GuiAcceptanceSupport.await(() -> onEdt(() -> find("ccpm.trend.tabs") != null), "plan views did not appear");
		var dialog = onEdt(CcpmTrendGuiAcceptanceTest::dialog);
		SwingUtilities.invokeAndWait(() -> { dialog.setAlwaysOnTop(true); dialog.toFront(); });
		var tabs = (JTabbedPane) onEdt(() -> find("ccpm.trend.tabs"));
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);

		for (int tab = 1; tab < 4; tab++) {
			int index = tab;
			click(robot, onEdt(() -> {
				Rectangle bounds = tabs.getBoundsAt(index);
				var origin = tabs.getLocationOnScreen();
				bounds.translate(origin.x, origin.y);
				return bounds;
			}));
			String name = List.of("fever", "date", "task").get(tab - 1);
			GuiAcceptanceSupport.await(() -> onEdt(() -> find("ccpm.trend." + name) != null), name + " did not open");
			var chart = onEdt(() -> find("ccpm.trend." + name));
			SwingUtilities.invokeAndWait(chart::requestFocusInWindow);
			GuiAcceptanceSupport.await(() -> onEdt(chart::isFocusOwner), name + " chart did not take focus");
			robot.keyPress(KeyEvent.VK_END);
			robot.keyRelease(KeyEvent.VK_END);
			var table = (JTable) onEdt(() -> find("ccpm.trend." + name + ".table"));
			GuiAcceptanceSupport.await(() -> onEdt(() -> table.getSelectedRow() >= 0), name + " did not select a row");
			capture(robot, dialog, name);
		}
		assertFalse(selections.isEmpty(), "a selected bar must report its tasks");
		assertFalse(selections.getLast().isEmpty());
		assertTrue(onEdt(() -> service.findBaseline(project) != null));
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(dirty, project.needsSaving());
		assertEquals(undo, project.getUndoController().canUndo());
	}

	@Test
	void readOnlyDocumentsShowThePlanViewsWithoutRecordOrRetract() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Project project = project();
		SwingUtilities.invokeAndWait(() -> project.setReadOnly(true));
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		boolean undo = project.getUndoController().canUndo();

		SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(null, project,
			CriticalChainStatusDialogBox.Surface.BUFFER_STATUS));
		GuiAcceptanceSupport.await(() -> onEdt(() -> find("ccpm.trend.tabs") != null), "plan views did not appear");
		var tabs = (JTabbedPane) onEdt(() -> find("ccpm.trend.tabs"));
		assertEquals(null, onEdt(() -> button(dialog(), UsabilityStrings.text("ccpm.recordObservation"))));
		assertEquals(null, onEdt(() -> button(dialog(), UsabilityStrings.text("ccpm.retractObservation"))));
		for (int tab = 1; tab < 4; tab++) {
			int index = tab;
			SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(index));
			String name = List.of("fever", "date", "task").get(tab - 1);
			var table = (JTable) onEdt(() -> find("ccpm.trend." + name + ".table"));
			assertTrue(onEdt(() -> table.getRowCount() > 0), name + " must show the reconstruction");
		}
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(dirty, project.needsSaving());
		assertEquals(undo, project.getUndoController().canUndo());
	}

	private static AbstractButton button(Container parent, String text) {
		for (Component child : parent.getComponents()) {
			if (child instanceof AbstractButton button && text.equals(button.getText())) return button;
			if (child instanceof Container nested) {
				AbstractButton found = button(nested, text);
				if (found != null) return found;
			}
		}
		return null;
	}

	/** Window-only evidence for review; written only when a directory is given. */
	private static void capture(Robot robot, Window window, String name) throws Exception {
		String directory = System.getenv("CCPM_SHOT_DIR");
		if (directory == null) return;
		robot.delay(300);
		ImageIO.write(robot.createScreenCapture(onEdt(window::getBounds)), "png", new File(directory, name + "-"
			+ System.getProperty("user.language") + "-" + System.getProperty("sun.java2d.uiScale", "default") + ".png"));
	}

	private static CriticalChainStatusDialogBox dialog() {
		for (Window window : Window.getWindows())
			if (window instanceof CriticalChainStatusDialogBox dialog && dialog.isShowing()) return dialog;
		return null;
	}

	private static Component find(String name) {
		Window dialog = dialog();
		return dialog == null ? null : find(dialog, name);
	}

	private static Component find(Container parent, String name) {
		for (Component child : parent.getComponents()) {
			if (!child.isVisible()) continue;
			if (name.equals(child.getName())) return child;
			if (child instanceof Container nested) {
				Component found = find(nested, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	/** An applied plan with three linked tasks, two of them finished, one late. */
	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-trend", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("CCPM trend acceptance");
		project.setForward(true);
		Task previous = null;
		for (String name : new String[] {"Design", "Build", "Test"}) {
			Task task = project.createScriptedTask();
			task.setName(name);
			task.setDuration(5L * 28_800_000L);
			if (previous != null) DependencyService.getInstance().newDependency(previous, task, DependencyType.FS, 0L, project);
			previous = task;
		}
		var service = new CriticalChainService();
		var settings = service.settings(project);
		settings.setEnabled(true);
		service.apply(project, null, settings);
		var tasks = List.copyOf(project.getTaskList());
		for (int index = 0; index < 2; index++) {
			Task task = (Task) tasks.get(index);
			long finish = task.getEnd() + index * 2L * 86_400_000L;
			((com.microproject.model.task.NormalTask) task).setActualFinish(finish);
		}
		return project;
	}
}
