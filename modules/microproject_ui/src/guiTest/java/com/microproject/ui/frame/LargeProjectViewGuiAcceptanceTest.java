/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.BulkScheduleBuilder;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.options.CalendarOption;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;

/** #403: with 10,000 tasks and 20,000 links, looking at the plan never builds the row list again. */
class LargeProjectViewGuiAcceptanceTest {
	private static final int TASKS = 10_000;
	private static final int PHASE = 100;
	private static final int DISTANCE = 20;

	private Robot robot;

	@Test
	void scrollingPaintingAndMovingTheMouseKeepTheRowList() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		long start = System.nanoTime();
		List<NormalTask> tasks = new ArrayList<>();
		Project project = project(tasks);
		int links = tasks.stream().mapToInt(task -> task.getPredecessorList().size()).sum();
		assertEquals(2 * TASKS - DISTANCE - 1, links);
		report("build " + (TASKS + TASKS / PHASE) + " rows, " + links + " links", start);
		start = System.nanoTime();
		try (var application = GuiProjectWindow.open(project)) {
			robot = application.robot();
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "large project painted");
			report("open the window", start);
			DocumentFrame document = onEdt(() -> application.manager().getCurrentFrame());
			SpreadSheet sheet = onEdt(document::getActiveSpreadSheet);
			Gantt gantt = onEdt(() -> document.getGanttView().getGantt());
			Object rows = onEdt(() -> rowList(sheet));
			assertTrue(onEdt(sheet::getRowCount) >= TASKS);

			JViewport viewport = onEdt(() -> (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, sheet));
			point(sheet);
			start = System.nanoTime();
			for (int notch = 0; notch < 40; notch++) robot.mouseWheel(3);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "wheel over the table");
			report("40 wheel turns over the table", start);
			assertTrue(onEdt(() -> viewport.getViewPosition().y) > 0, "the wheel must scroll the table");
			assertSame(rows, onEdt(() -> rowList(sheet)));

			start = System.nanoTime();
			for (int step = 1; step <= 20; step++) {
				int row = TASKS * step / 21;
				onEdt(() -> {
					viewport.setViewPosition(new Point(0, sheet.getCellRect(row, 0, true).y));
					return null;
				});
				GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "jump to row " + row);
			}
			report("20 jumps across the whole plan", start);
			assertSame(rows, onEdt(() -> rowList(sheet)));

			Point chart = point(gantt);
			start = System.nanoTime();
			for (int step = 0; step < 60; step++) robot.mouseMove(chart.x + step * 4 % 200, chart.y + step * 3 % 150);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "mouse over the chart");
			report("60 mouse moves over the chart", start);
			start = System.nanoTime();
			for (int paint = 0; paint < 10; paint++)
				onEdt(() -> {
					gantt.paintImmediately(gantt.getVisibleRect());
					sheet.paintImmediately(sheet.getVisibleRect());
					return null;
				});
			report("10 paints of table and chart", start);
			assertSame(rows, onEdt(() -> rowList(sheet)), "looking at the plan must not build the row list again");
			assertSame(rows, onEdt(() -> gantt.getCache().getVisibleNodes().getProjectionIndex()), "table and chart share it");

			NormalTask last = tasks.getLast();
			long end = last.getEnd();
			start = System.nanoTime();
			onEdt(() -> {
				NodeModel model = sheet.getCache().getModel();
				model.setFieldValue(Configuration.getFieldFromId("Field.duration"), model.search(tasks.getFirst()), this,
					10L * CalendarOption.getInstance().getMillisPerDay(), null, NodeModel.NORMAL);
				return null;
			});
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "edit shown");
			report("change the duration of the first task", start);
			assertTrue(last.getEnd() > end, "the edit must reach the last task");
		}
	}

	private static Object rowList(SpreadSheet sheet) {
		return sheet.getCache().getVisibleNodes().getProjectionIndex();
	}

	private static void report(String step, long start) {
		System.out.printf("MEASURED %s: %.0f ms%n", step, (System.nanoTime() - start) / 1e6);
	}

	/** Moves the pointer into the visible part of the component. */
	private Point point(Component component) throws Exception {
		Point point = onEdt(() -> {
			var visible = ((javax.swing.JComponent) component).getVisibleRect();
			Point origin = component.getLocationOnScreen();
			return new Point(origin.x + visible.x + Math.min(80, visible.width / 2), origin.y + visible.y + Math.min(80, visible.height / 2));
		});
		robot.mouseMove(point.x, point.y);
		return point;
	}

	/** A chain through every task, and a second link to each task from the one 20 rows above. */
	private static Project project(List<NormalTask> tasks) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("Large plan", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Large plan");
		long day = CalendarOption.getInstance().getMillisPerDay();
		for (int phase = 0; phase < TASKS / PHASE; phase++) {
			Node summary = NodeFactory.getInstance().createNode(task(project, "Phase " + phase));
			project.getTaskModel().add(null, List.of(summary), NodeModel.NORMAL);
			List<Node> children = new ArrayList<>();
			for (int i = 0; i < PHASE; i++) {
				NormalTask task = task(project, "Task " + tasks.size());
				task.setRawDuration(day); // the chain ends after 40 years, within the dates a plan can hold
				tasks.add(task);
				children.add(NodeFactory.getInstance().createNode(task));
			}
			project.getTaskModel().add(summary, children, NodeModel.NORMAL);
		}
		DependencyService.getInstance().connect(new ArrayList<>(tasks), project, null);
		for (int i = DISTANCE; i < TASKS; i++)
			DependencyService.getInstance().newDependency(tasks.get(i - DISTANCE), tasks.get(i), DependencyType.Kind.FS, 0L, project);
		BulkScheduleBuilder.initialize(project, false, false);
		undo.clear();
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setName(name);
		return task;
	}

	private static <T> T onEdt(Callable<T> read) throws Exception {
		Object[] value = new Object[1];
		Exception[] failure = new Exception[1];
		SwingUtilities.invokeAndWait(() -> {
			try { value[0] = read.call(); } catch (Exception e) { failure[0] = e; }
		});
		if (failure[0] != null) throw failure[0];
		@SuppressWarnings("unchecked") T result = (T) value[0];
		return result;
	}
}
