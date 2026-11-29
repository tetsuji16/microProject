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

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/** Hovering a Calendar view task bar shows the task details; the Options choice turns the tip off. */
class CalendarBarTooltipGuiAcceptanceTest {
	private CalendarViewDialogBox calendar;
	private boolean originalTooltip;

	@AfterEach
	void restore() throws Exception {
		new GlobalPreferences().setShowCalendarBarTooltip(originalTooltip);
		if (calendar != null) onEdt(() -> { calendar.dispose(); return null; });
	}

	@Test
	void barsShowTaskDetailsAndTheOptionTurnsThemOff() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Calendar view coverage.");
		GlobalPreferences preferences = new GlobalPreferences();
		originalTooltip = preferences.isShowCalendarBarTooltip();
		preferences.setShowCalendarBarTooltip(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar-tooltip", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Hover target");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		project.recalculate();

		calendar = onEdt(() -> {
			CalendarViewDialogBox dialog = new CalendarViewDialogBox(null, project);
			dialog.setLocation(40, 40);
			dialog.setVisible(true);
			return dialog;
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> calendar.isShowing() && calendar.getTaskBarBounds(task) != null),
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

		preferences.setShowCalendarBarTooltip(false);
		assertNull(onEdt(() -> calendar.getTaskBarTooltipAt(onBar)), "the option must turn the tooltip off without a restart");
		preferences.setShowCalendarBarTooltip(true);
		assertEquals(tip, onEdt(() -> calendar.getTaskBarTooltipAt(onBar)));
	}
}
