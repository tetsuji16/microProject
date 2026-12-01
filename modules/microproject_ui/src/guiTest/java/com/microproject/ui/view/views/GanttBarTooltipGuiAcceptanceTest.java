/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;

import javax.swing.JComponent;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/**
 * Resting the pointer on a Gantt chart task bar shows the task details, as Microsoft Project does.
 * The chart keeps its chart-wide right-click hint everywhere else, and the Options choice turns the
 * task details off without a restart.
 */
class GanttBarTooltipGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private GraphicManager previousGraphicManager;
	private boolean previousRibbonUi;
	private boolean previousNewLook;
	private boolean environmentCaptured;
	private boolean tooltipCaptured;
	private boolean originalTooltip;

	@AfterEach
	void closeWindow() throws Exception {
		if (tooltipCaptured) new GlobalPreferences().setShowTaskBarTooltip(originalTooltip);
		SwingUtilities.invokeAndWait(() -> {
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
		});
		if (environmentCaptured) {
			Environment.setRibbonUI(previousRibbonUi);
			Environment.setNewLook(previousNewLook);
		}
	}

	@Test
	void ganttBarsShowTaskDetailsAndTheOptionTurnsThemOff() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Gantt chart coverage.");
		GlobalPreferences preferences = new GlobalPreferences();
		originalTooltip = preferences.isShowTaskBarTooltip();
		tooltipCaptured = true;
		preferences.setShowTaskBarTooltip(true);
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		environmentCaptured = true;
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);

		Project project = project();
		DocumentFrame[] document = new DocumentFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			previousGraphicManager = GraphicManager.getInstance();
			window = new MainRibbonFrame("Gantt ScreenTip acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			document[0] = manager.addProjectFrame(project);
			window.setSize(new Dimension(1400, 800));
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		Gantt gantt = onEdt(() -> document[0].getGanttView().getGantt());
		GuiAcceptanceSupport.await(() -> onEdt(() -> document[0].isShowing() && gantt.getWidth() > 0
			&& gantt.getHeight() > 0), "the Gantt chart did not become visible");
		onEdt(() -> { document[0].getGanttView().getCache().update(); return null; });

		String name = "Hover target";
		Point onBar = awaitPoint(gantt, name);
		assertNotNull(onBar, "the visible Gantt chart must draw the task bar");
		String tip = onEdt(() -> gantt.getTaskBarTooltipAt(onBar));
		assertNotNull(tip, "a Gantt task bar must show its details");
		assertTrue(tip.contains("<b>" + name + "</b>"), tip);
		assertTrue(tip.contains("→"), tip);
		assertTrue(tip.contains("0%"), tip);
		assertTrue(tip.contains(Messages.getString("Field.resourceNames")), tip);

		// The ScreenTip must reach the manager that paints it, not only the accessor above.
		hover(gantt, onBar);
		GuiAcceptanceSupport.await(() -> onEdt(() -> visibleTooltip(name)),
			"resting on a Gantt bar must show the task ScreenTip");

		String chartHint = Messages.getString("Text.rightClickForOptions");
		Point offBar = awaitPoint(gantt, null);
		assertNotNull(offBar, "the chart must keep points that are not on a bar");
		assertEquals(chartHint, onEdt(() -> gantt.getToolTipText(mouseEvent(gantt, MouseEvent.MOUSE_MOVED, offBar))),
			"empty chart space keeps the chart-wide hint");
		assertEquals(tip, onEdt(() -> gantt.getToolTipText(mouseEvent(gantt, MouseEvent.MOUSE_MOVED, onBar))),
			"the hover route must return the task details for a bar");

		preferences.setShowTaskBarTooltip(false);
		assertNull(onEdt(() -> gantt.getTaskBarTooltipAt(onBar)),
			"the option must turn the task details off without a restart");
		assertEquals(chartHint, onEdt(() -> gantt.getToolTipText(mouseEvent(gantt, MouseEvent.MOUSE_MOVED, onBar))),
			"with the option off a bar reports only the chart-wide hint");
		preferences.setShowTaskBarTooltip(true);
		assertEquals(tip, onEdt(() -> gantt.getTaskBarTooltipAt(onBar)));
	}

	/** First visible chart point whose ScreenTip contains the name, or is absent when the name is null. */
	private static Point awaitPoint(Gantt gantt, String expectedName) throws Exception {
		Rectangle visible = onEdt(gantt::getVisibleRect);
		return awaitFirst(() -> onEdt(() -> {
			for (int y = visible.y; y < visible.y + visible.height; y += 2)
				for (int x = visible.x; x < visible.x + visible.width; x += 4) {
					Point point = new Point(x, y);
					String tip = gantt.getTaskBarTooltipAt(point);
					if (expectedName == null ? tip == null : tip != null && tip.contains(expectedName)) return point;
				}
			return null;
		}), expectedName == null ? "no chart point outside a bar" : "the task bar point was not found");
	}

	private static Point awaitFirst(java.util.function.Supplier<Point> finder, String message) throws Exception {
		Point[] found = new Point[1];
		GuiAcceptanceSupport.await(() -> (found[0] = finder.get()) != null, message);
		return found[0];
	}

	/** Drives the same ToolTipManager listener a resting pointer drives, without moving the OS pointer. */
	private static void hover(JComponent target, Point point) throws Exception {
		onEdt(() -> {
			ToolTipManager manager = ToolTipManager.sharedInstance();
			manager.mouseEntered(mouseEvent(target, MouseEvent.MOUSE_ENTERED, point));
			manager.mouseMoved(mouseEvent(target, MouseEvent.MOUSE_MOVED, point));
			return null;
		});
	}

	private static MouseEvent mouseEvent(JComponent target, int id, Point point) {
		return new MouseEvent(target, id, System.currentTimeMillis(), 0, point.x, point.y, 0, false);
	}

	private static boolean visibleTooltip(String expectedText) {
		for (Window window : Window.getWindows())
			if (window.isVisible() && containsTooltip(window, expectedText)) return true;
		return false;
	}

	private static boolean containsTooltip(Component component, String expectedText) {
		if (component instanceof JToolTip tooltip && tooltip.getTipText() != null
			&& tooltip.getTipText().contains(expectedText)) return true;
		if (component instanceof Container container)
			for (Component child : container.getComponents())
				if (containsTooltip(child, expectedText)) return true;
		return false;
	}

	private static <T> T onEdt(java.util.function.Supplier<T> action) {
		java.util.concurrent.atomic.AtomicReference<T> result = new java.util.concurrent.atomic.AtomicReference<>();
		java.util.concurrent.atomic.AtomicReference<RuntimeException> failure = new java.util.concurrent.atomic.AtomicReference<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				try {
					result.set(action.get());
				} catch (RuntimeException exception) {
					failure.set(exception);
				}
			});
		} catch (Exception interrupted) {
			throw new IllegalStateException(interrupted);
		}
		if (failure.get() != null) throw failure.get();
		return result.get();
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("gantt-tooltip", undo), undo);
		project.initialize(false, false);
		project.setName("Gantt ScreenTip");
		NormalTask task = project.createScriptedTask();
		task.setName("Hover target");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		project.recalculate();
		return project;
	}
}
