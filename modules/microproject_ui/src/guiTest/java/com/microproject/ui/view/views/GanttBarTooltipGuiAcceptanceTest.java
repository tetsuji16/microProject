/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.i18n.Messages;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.preference.GlobalPreferences;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.ScreenTipGuiSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttUI;
import com.microproject.ui.view.model.cache.GraphicNode;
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
		prepare();
		Fixture fixture = fixture(false);
		Gantt gantt = showChart(fixture.project());
		String name = fixture.task().getName();
		Point onBar = awaitPoint(gantt, name);
		assertNotNull(onBar, "the visible Gantt chart must draw the task bar");
		String tip = onEdt(() -> gantt.getTaskBarTooltipAt(onBar));
		assertNotNull(tip, "a Gantt task bar must show its details");
		assertTrue(tip.contains("<b>" + name + "</b>"), tip);
		assertTrue(tip.contains("0%"), tip);
		assertTrue(tip.contains(Messages.getString("Field.resourceNames")), tip);
		ScreenTipGuiSupport.hover(new GuiRobot(), window, gantt, onBar, tip);

		String chartHint = Messages.getString("Text.rightClickForOptions");
		Point offBar = awaitPoint(gantt, null);
		assertNotNull(offBar, "the chart must keep points that are not on a bar");
		assertEquals(chartHint, onEdt(() -> gantt.getToolTipText(mouseEvent(gantt, MouseEvent.MOUSE_MOVED, offBar))),
			"empty chart space keeps the chart-wide hint");
		assertEquals(tip, onEdt(() -> gantt.getToolTipText(mouseEvent(gantt, MouseEvent.MOUSE_MOVED, onBar))),
			"the hover route must return the task details for a bar");

		GlobalPreferences preferences = new GlobalPreferences();
		preferences.setShowTaskBarTooltip(false);
		assertNull(onEdt(() -> gantt.getTaskBarTooltipAt(onBar)),
			"the option must turn the task details off without a restart");
		assertEquals(chartHint, onEdt(() -> gantt.getToolTipText(mouseEvent(gantt, MouseEvent.MOUSE_MOVED, onBar))),
			"with the option off a bar reports only the chart-wide hint");
		preferences.setShowTaskBarTooltip(true);
		assertEquals(tip, onEdt(() -> gantt.getTaskBarTooltipAt(onBar)));
		ScreenTipGuiSupport.assertProjectDatesOnly(fixture.task(), tip);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void robotHoversAlongPaintedSegmentsButNotTheirGaps(boolean split) throws Exception {
		prepare();
		Fixture fixture = fixture(split);
		Gantt gantt = showChart(fixture.project());
		var task = fixture.task();
		List<ScheduleInterval> segments = new ArrayList<>();
		task.consumeIntervals(interval -> segments.add(new ScheduleInterval(interval.getStart(), interval.getEnd())));
		assertEquals(split ? 3 : 1, segments.size(), "the fixture must have the requested scheduled segments");
		List<Point> barPoints = new ArrayList<>();
		List<Point> gapPoints = new ArrayList<>();
		onEdt(() -> {
			GanttUI ui = (GanttUI) gantt.getUI();
			for (int row = 0; row < gantt.getCache().getSize(); row++) {
				if (!(gantt.getCache().getElementAt(row) instanceof GraphicNode node) || node.getNode().getImpl() != task) continue;
				int y = (int) Math.round(ui.getBarY(row) + ui.getGanttRenderer().barShapeFor(node).offset() + ui.getGanttRenderer().barShapeFor(node).height() / 2);
				var coord = gantt.getCoord();
				for (int i = 0; i < segments.size(); i++) {
					var segment = segments.get(i);
					double left = coord.toX(segment.getStart());
					double right = coord.toX(segment.getEnd());
					for (double fraction : new double[]{0.18, 0.5, 0.82})
						barPoints.add(new Point((int) Math.round(left + (right - left) * fraction), y));
					if (i > 0) {
						double precedingRight = coord.toX(segments.get(i - 1).getEnd());
						gapPoints.add(new Point((int) Math.round((precedingRight + left) / 2), y));
					}
				}
				break;
			}
			return null;
		});
		assertEquals(3 * segments.size(), barPoints.size(), "the genuine task must have a visible Gantt row");
		Rectangle visible = onEdt(gantt::getVisibleRect);
		GuiRobot robot = new GuiRobot();
		for (Point point : barPoints) {
			assertTrue(visible.contains(point), "test point must be visible: " + point);
			ScreenTipGuiSupport.hover(robot, window, gantt, point, "<b>" + task.getName() + "</b>");
		}
		String hint = Messages.getString("Text.rightClickForOptions");
		for (Point point : gapPoints) {
			assertTrue(visible.contains(point), "test gap must be visible: " + point);
			assertNull(onEdt(() -> gantt.getTaskBarTooltipAt(point)), "a split gap must not show task details: " + point);
			ScreenTipGuiSupport.hover(robot, window, gantt, point, hint);
		}
	}

	private void prepare() {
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
	}

	private Gantt showChart(Project project) throws Exception {
		DocumentFrame[] document = new DocumentFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Gantt ScreenTip acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			document[0] = manager.addProjectFrame(project);
			window.setSize(new Dimension(1400, 800));
			window.setLocation(40, 40);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		Gantt gantt = onEdt(() -> document[0].getGanttView().getGantt());
		GuiAcceptanceSupport.await(() -> onEdt(() -> document[0].isShowing() && gantt.getWidth() > 0
			&& gantt.getHeight() > 0), "the Gantt chart did not become visible");
		onEdt(() -> { document[0].getGanttView().getCache().update(); return null; });
		return gantt;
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

	private static MouseEvent mouseEvent(JComponent target, int id, Point point) {
		return new MouseEvent(target, id, System.currentTimeMillis(), 0, point.x, point.y, 0, false);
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

	private record Fixture(Project project, NormalTask task) { }

	private Fixture fixture(boolean split) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("gantt-tooltip", undo), undo);
		project.initialize(false, false);
		project.setName("Gantt ScreenTip");
		NormalTask task = project.createScriptedTask();
		task.setName("Hover target");
		task.setManuallyScheduled(false);
		long day = 8L * WorkCalendar.MILLIS_IN_HOUR;
		task.setDuration((split ? 6L : 2L) * day);
		project.recalculate();
		if (split) {
			WorkCalendar calendar = task.getEffectiveWorkCalendar();
			long gapOne = calendar.add(task.getStart(), day, false);
			long endOne = calendar.add(gapOne, day, false);
			long gapTwo = calendar.add(endOne, day, false);
			long endTwo = calendar.add(gapTwo, day, false);
			ScheduleService.getInstance().split(this, task, gapOne, endOne, undo.getEditSupport());
			ScheduleService.getInstance().split(this, task, gapTwo, endTwo, undo.getEditSupport());
			project.recalculate();
		}
		return new Fixture(project, task);
	}
}
