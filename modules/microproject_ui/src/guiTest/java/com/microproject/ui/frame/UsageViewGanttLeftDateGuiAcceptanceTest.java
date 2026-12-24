/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_GANTT;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_USAGE_DETAIL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.GraphicsEnvironment;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.undo.DataFactoryUndoController;

/** The Gantt chart and the usage views share one time axis; opening one must not move the other (#3036). */
class UsageViewGanttLeftDateGuiAcceptanceTest {
	private static final double MINUTE = 60_000d;

	@Test
	void openingAUsageViewKeepsTheDateAtTheLeftEdgeOfTheGanttChart() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		Project project = project();
		try (var app = GuiProjectWindow.open(project)) {
			var frame = app.manager().getCurrentFrame();
			Gantt gantt = onEdt(() -> frame.getGanttView().getGantt());
			double before = leftDate(gantt);
			double tolerance = MINUTE + 1.5d / onEdt(() -> pixelsPerMilli(gantt));
			System.out.println("GUI-EVIDENCE start " + describe(gantt));
			long end = 0;
			for (int round = 1; round <= 3; round++) {
				for (String usage : List.of(ACTION_TASK_USAGE_DETAIL, ACTION_RESOURCE_USAGE_DETAIL)) {
					activate(app, frame, usage);
					ScaledScrollPane pane = onEdt(() -> UiComponentWalker.flatten(app.window()).stream()
						.filter(ScaledScrollPane.class::isInstance).map(ScaledScrollPane.class::cast)
						.filter(JComponent::isShowing).findFirst().orElse(null));
					assertNotNull(pane, usage + " shows no time axis");
					System.out.println("GUI-EVIDENCE " + usage + " x=" + onEdt(() -> pane.getViewport().getViewPosition().x)
						+ " date=" + Instant.ofEpochMilli((long) (double) onEdt(() -> gantt.getCoord().toTime(pane.getViewport().getViewPosition().x))));
					activate(app, frame, ACTION_GANTT);
					System.out.println("GUI-EVIDENCE gantt after " + usage + " round " + round + " " + describe(gantt));
					assertEquals(before, leftDate(gantt), tolerance, "left date of the Gantt chart after " + usage + ", round " + round
						+ ": " + describe(gantt));
				}
				long roundEnd = onEdt(() -> gantt.getCoord().getEnd());
				if (round > 1) assertEquals(end, roundEnd, "opening the views again must not extend the time axis: " + describe(gantt));
				end = roundEnd;
			}
		}
	}

	private static void activate(GuiProjectWindow app, DocumentFrame frame, String view) throws Exception {
		SwingUtilities.invokeAndWait(() -> frame.activateView(view));
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(app.robot(), view);
	}

	private static double leftDate(Gantt gantt) throws Exception {
		return onEdt(() -> gantt.getCoord().toTime(((JViewport) gantt.getParent()).getViewPosition().x));
	}

	private static double pixelsPerMilli(Gantt gantt) {
		CoordinatesConverter coord = gantt.getCoord();
		return coord.toX(coord.toTime(0) + 86_400_000d) / 86_400_000d;
	}

	private static String describe(Gantt gantt) throws Exception {
		double date = leftDate(gantt);
		return onEdt(() -> "x=" + ((JViewport) gantt.getParent()).getViewPosition().x + " date=" + Instant.ofEpochMilli((long) date)
			+ " origin=" + Instant.ofEpochMilli(gantt.getCoord().getOrigin()) + " end=" + Instant.ofEpochMilli(gantt.getCoord().getEnd())
			+ " width=" + gantt.getCoord().getWidth() + " view=" + gantt.getWidth() + " dayPx=" + pixelsPerMilli(gantt) * 86_400_000d);
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("usage-left-date", undo), undo);
		project.initialize(false, false);
		for (int index = 1; index <= 5; index++) project.createScriptedTask().setName("Task " + index);
		return project;
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}
}
