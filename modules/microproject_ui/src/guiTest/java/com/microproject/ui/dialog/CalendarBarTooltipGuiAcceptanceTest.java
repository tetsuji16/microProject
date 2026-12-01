/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JToolTip;
import javax.swing.ToolTipManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Hovering a Calendar view task bar shows the task details, and the Options choice turns the
 * ScreenTip off. The Calendar view is opened the way the application opens it — as the embedded
 * panel — and the ScreenTip is read through the ToolTipManager that draws it, so a bar the tests
 * can find is a ScreenTip the user really gets.
 */
class CalendarBarTooltipGuiAcceptanceTest {
	private JFrame frame;
	private boolean originalTooltip;

	@AfterEach
	void restore() throws Exception {
		new GlobalPreferences().setShowTaskBarTooltip(originalTooltip);
		if (frame != null) onEdt(() -> { frame.dispose(); return null; });
	}

	@Test
	void barsShowTaskDetailsAndTheOptionTurnsThemOff() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Calendar view coverage.");
		GlobalPreferences preferences = new GlobalPreferences();
		originalTooltip = preferences.isShowTaskBarTooltip();
		preferences.setShowTaskBarTooltip(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar-tooltip", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Hover target");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		project.recalculate();

		frame = onEdt(() -> {
			JFrame window = new JFrame("Calendar ScreenTip acceptance");
			window.setContentPane(CalendarViewDialogBox.createEmbeddedPanel(null, project));
			window.setSize(1000, 700);
			window.setLocation(40, 40);
			window.setVisible(true);
			return window;
		});
		CalendarViewDialogBox calendar = onEdt(() -> (CalendarViewDialogBox) ((JComponent) frame.getContentPane())
			.getClientProperty(CalendarViewDialogBox.DIALOG_PROPERTY));
		assertNotNull(calendar, "the embedded Calendar panel must carry its dialog");
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.isShowing() && calendar.getTaskBarBounds(task) != null),
			"the Calendar view did not draw the task bar");
		Rectangle bar = onEdt(() -> calendar.getTaskBarBounds(task));
		Point onBar = new Point(bar.x + bar.width / 2, bar.y + bar.height / 2);
		Point offBar = new Point(bar.x + bar.width / 2, bar.y + bar.height + 1);

		String tip = onEdt(() -> calendar.getTaskBarTooltipAt(onBar));
		assertNotNull(tip, "a task bar must show a tooltip");
		assertTrue(tip.contains("Hover target"), tip);
		assertTrue(tip.contains("→"), tip);
		assertTrue(tip.contains("0%"), tip);
		assertNull(onEdt(() -> calendar.getTaskBarTooltipAt(offBar)), "outside a bar no task tooltip is shown");

		// The ScreenTip must reach the manager that paints it, not only the accessor above.
		JComponent canvas = onEdt(() -> canvasOf(frame.getContentPane()));
		hover(canvas, onBar);
		GuiAcceptanceSupport.await(() -> onEdt(() -> visibleTooltip("Hover target")),
			"resting on a Calendar bar must show the task ScreenTip");

		preferences.setShowTaskBarTooltip(false);
		assertNull(onEdt(() -> calendar.getTaskBarTooltipAt(onBar)), "the option must turn the tooltip off without a restart");
		preferences.setShowTaskBarTooltip(true);
		assertEquals(tip, onEdt(() -> calendar.getTaskBarTooltipAt(onBar)));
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

	private static JComponent canvasOf(Component component) {
		if (component instanceof JComponent candidate
			&& component.getClass().getSimpleName().equals("CalendarCanvas")) return candidate;
		if (component instanceof Container container)
			for (Component child : container.getComponents()) {
				JComponent found = canvasOf(child);
				if (found != null) return found;
			}
		return null;
	}
}
