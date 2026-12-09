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

import javax.swing.JComponent;
import javax.swing.JFrame;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.ScreenTipGuiSupport;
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
		task.setManuallyScheduled(false);
		task.setDuration(16L * WorkCalendar.MILLIS_IN_HOUR);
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
		assertNotNull(canvas);
		ScreenTipGuiSupport.hover(new GuiRobot(), frame, canvas, onBar, tip);

		preferences.setShowTaskBarTooltip(false);
		assertNull(onEdt(() -> calendar.getTaskBarTooltipAt(onBar)), "the option must turn the tooltip off without a restart");
		preferences.setShowTaskBarTooltip(true);
		assertEquals(tip, onEdt(() -> calendar.getTaskBarTooltipAt(onBar)));
		ScreenTipGuiSupport.assertProjectDatesOnly(task, tip);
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
