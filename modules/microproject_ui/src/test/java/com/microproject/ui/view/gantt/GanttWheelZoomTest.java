package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.InvocationTargetException;
import java.time.Instant;

import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.KeyStroke;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.synchro.ScrollPaneSynchronizer;
import com.microproject.ui.view.views.synchro.Synchronizer;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Regression test for #203: Ctrl+mouse-wheel must zoom the Gantt timescale
 * (matching MS Project) instead of being swallowed by the graph interactor.
 */
class GanttWheelZoomTest {

	@Test
	void keypadZoomShortcutsAreNotRegisteredOnTheGanttComponent() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			var inputMap = gantt.getInputMap(Gantt.WHEN_IN_FOCUSED_WINDOW);
			var actionMap = gantt.getActionMap();
			Object zoomIn = inputMap.get(KeyStroke.getKeyStroke(KeyEvent.VK_DIVIDE, InputEvent.CTRL_DOWN_MASK));
			Object zoomOut = inputMap.get(KeyStroke.getKeyStroke(KeyEvent.VK_MULTIPLY, InputEvent.CTRL_DOWN_MASK));
			assertFalse(hasLocalBinding(inputMap, KeyStroke.getKeyStroke(KeyEvent.VK_DIVIDE, InputEvent.CTRL_DOWN_MASK)),
				"Ctrl+/ must be registered on the document root pane only");
			assertFalse(hasLocalBinding(inputMap, KeyStroke.getKeyStroke(KeyEvent.VK_MULTIPLY, InputEvent.CTRL_DOWN_MASK)),
				"Ctrl+* must be registered on the document root pane only");
			assertFalse(hasLocalAction(actionMap, "GanttKeypadZoomIn"));
			assertFalse(hasLocalAction(actionMap, "GanttKeypadZoomOut"));
		} finally {
			gantt.cleanUp();
		}
		});
	}

	private static boolean hasLocalAction(javax.swing.ActionMap actionMap, Object key) {
		Object[] keys = actionMap.keys();
		if (keys == null)
			return false;
		for (Object localKey : keys) {
			if (key.equals(localKey))
				return true;
		}
		return false;
	}

	@Test
	void undoRedoShortcutsAreLeftToTheDocumentRootPane() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			var inputMap = gantt.getInputMap(Gantt.WHEN_IN_FOCUSED_WINDOW);
			assertFalse(hasLocalBinding(inputMap, KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
			assertFalse(hasLocalBinding(inputMap, KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK)));
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void ctrlWheelDownZoomsOutTheTimescale() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			CoordinatesConverter coord = new CoordinatesConverter(gantt.getProject());
			gantt.setCoord(coord);
			assertEquals(java.util.List.of(gantt), java.util.Arrays.asList(coord.getTimeScaleListeners()));
			assertTrue(coord.canZoomOut(), "default scale must allow zooming out for the test to be meaningful");

			JScrollPane chartPane = chartPaneForTest(gantt);
			JScrollPane otherPane = new JScrollPane(new JPanel());
			Synchronizer synchronizer = new Synchronizer();
			synchronizer.addSynchro(chartPane, otherPane, ScrollPaneSynchronizer.HORIZONTAL);

			int before = coord.getTimescaleManager().getCurrentScaleIndex();
			dispatchCtrlWheel(chartPane, gantt, 10, 1);

			int after = coord.getTimescaleManager().getCurrentScaleIndex();
			assertTrue(after > before, "Ctrl+wheel down should zoom out (increase scale index), was " + before + " -> " + after);
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void ctrlWheelKeepsTheCursorDateAnchored() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			CoordinatesConverter coord = new CoordinatesConverter(gantt.getProject());
			gantt.setCoord(coord);

			JScrollPane chartPane = chartPaneForTest(gantt);
			JScrollPane otherPane = new JScrollPane(new JPanel());
			Synchronizer synchronizer = new Synchronizer();
			synchronizer.addSynchro(chartPane, otherPane, ScrollPaneSynchronizer.HORIZONTAL);

			// Zoom out once so a zoom-in (which can anchor without left-edge clamping) is available.
			assertTrue(coord.canZoomOut(), "default scale must allow zooming out");
			dispatchCtrlWheel(chartPane, gantt, 150, 1);
			assertTrue(coord.canZoomIn(), "after zooming out a zoom-in must be available");

			int cursorX = 150;
			double anchorDate = coord.toTime(cursorX);
			dispatchCtrlWheel(chartPane, gantt, cursorX, -1);

			int left = chartPane.getViewport().getViewPosition().x;
			int expectedLeft = (int) Math.round(coord.toX(anchorDate)) - cursorX;
			assertTrue(expectedLeft >= 0, "test setup must avoid left-edge clamping, was " + expectedLeft);
			// The viewport position is an integer while the date-to-pixel conversion is
			// floating point; a one-pixel difference is expected across JDK/font metrics.
			assertTrue(Math.abs(expectedLeft - left) <= 1,
					"the date under the cursor must stay at the cursor screen x (expected "
							+ expectedLeft + ", actual " + left + ")");
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void ctrlWheelKeepsTheDateUnderTheCursorWhenScrolledAwayFromTheStart() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			ZoomFixture fixture = scrolledFixture(gantt, 900);
			int cursorX = fixture.viewX + 120; // content x under the mouse
			double anchorDate = fixture.coord.toTime(cursorX);

			dispatchCtrlWheel(fixture.pane, gantt, cursorX, -1);

			assertDateAtViewportOffset(fixture, anchorDate, 120);
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void ctrlWheelZoomBeforeTheEarliestTaskStaysOnTheViewedPeriodInsteadOfJumping() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			ZoomFixture fixture = scrolledFixture(gantt, 150);
			long earliestTask = gantt.getProject().getEarliestStartingTaskOrStart();
			int cursorX = fixture.viewX + 80;
			double anchorDate = fixture.coord.toTime(cursorX);
			assertTrue(anchorDate < earliestTask, "setup must view the period before the earliest task");

			dispatchCtrlWheel(fixture.pane, gantt, cursorX, -1);

			// Zoom contract: the viewed date is never clamped to the earliest task start.
			assertDateAtViewportOffset(fixture, anchorDate, 80);
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void buttonZoomAnchorsOnAVisibleSelectedTaskStartOtherwiseOnTheViewportCenter() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			ZoomFixture fixture = scrolledFixture(gantt, 900);
			int extent = fixture.pane.getViewport().getExtentSize().width;
			double visibleTaskStart = fixture.coord.toTime(fixture.viewX + 60);

			assertTrue(ScrollPaneSynchronizer.zoomIn(gantt, visibleTaskStart));
			assertDateAtViewportOffset(fixture, visibleTaskStart, 60);

			ZoomFixture second = scrolledFixture(newGantt(), 900);
			double centerDate = second.coord.toTime(second.viewX + extent / 2.0d);
			double offscreenTaskStart = second.coord.toTime(second.viewX + extent + 400);
			assertTrue(ScrollPaneSynchronizer.zoomIn(second.gantt, offscreenTaskStart));
			assertDateAtViewportOffset(second, centerDate, extent / 2);
			second.gantt.cleanUp();
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void wheelZoomInKeepsTheNearestVisibleTaskEdgeOrTheDateInsideTheBar() {
		onEdt(() -> {
			Gantt gantt = newGantt();
			Project project = gantt.getProject();
			project.initialize(false, false);
			var task = project.createScriptedTask();
			task.setName("Visible task");
			project.recalculate();
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "wheel-test", null);
			try {
				cache.update();
				gantt.setCache(cache);
				ZoomFixture fixture = scrolledFixture(gantt, 900);
				var viewport = fixture.pane.getViewport();
				long start = task.getStart();
				long end = task.getEnd();
				fixture.coord.zoomOut();
				gantt.synchronizeViewportSize();
				int left = (int) Math.round(fixture.coord.toX(start)) - 80;
				viewport.setViewPosition(new java.awt.Point(left, 0));
				assertEquals(left, viewport.getViewPosition().x);
				dispatchCtrlWheel(fixture.pane, gantt, left + 10, -1);
				assertDateAtViewportOffset(fixture, start, 80);

				int blank = viewport.getViewPosition().x + 220;
				double blankDate = fixture.coord.toTime(blank);
				dispatchCtrlWheel(fixture.pane, gantt, blank, 1);
				assertDateAtViewportOffset(fixture, blankDate, 220);

				int finishOffset = (int) Math.round(fixture.coord.toX(end)) - viewport.getViewPosition().x;
				assertTrue(finishOffset > 0 && finishOffset < 220);
				dispatchCtrlWheel(fixture.pane, gantt, viewport.getViewPosition().x + 220, -1);
				assertDateAtViewportOffset(fixture, end, finishOffset);

				int middle = (int) Math.round(fixture.coord.toX((start + end) / 2));
				int offset = middle - viewport.getViewPosition().x;
				assertTrue(offset > 0 && offset < viewport.getWidth());
				double date = fixture.coord.toTime(middle);
				dispatchCtrlWheel(fixture.pane, gantt, middle, -1);
				assertDateAtViewportOffset(fixture, date, offset);
				assertEquals(start, task.getStart());
				assertEquals(end, task.getEnd());
			} finally {
				gantt.cleanUp();
				cache.close();
				reference.close();
			}
		});
	}

	@Test
	void wheelAnchorUsesOnlyVisibleIntervalsAndRetainsFractionalEdges() {
		onEdt(() -> {
			Gantt gantt = newGantt();
			Project project = gantt.getProject();
			project.initialize(false, false);
			var task = project.createScriptedTask();
			task.setName("Clipped task");
			project.recalculate();
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "wheel-edge", null);
			try {
				cache.update();
				gantt.setCache(cache);
				long start = task.getStart();
				double millisPerPixel = (task.getEnd() - start) / 10.0;
				assertTrue(millisPerPixel > 0);
				// Project a real task onto exactly ten pixels, independent of the current scale and zone.
				class TestScale extends CoordinatesConverter {
					double edgeX;
					TestScale(Project owner) { super(owner); }
					@Override public double toX(double t) { return (t - start) / millisPerPixel + edgeX; }
					@Override public double toTime(double x) { return start + (x - edgeX) * millisPerPixel; }
				}
				var scale = new TestScale(project);
				gantt.setCoord(scale);
				var visible = new java.awt.Rectangle(100, 0, 100, 60);
				scale.edgeX = 90;
				assertEquals(scale.toTime(110), gantt.wheelZoomDate(visible, 110), "touching left only");
				scale.edgeX = 90.25;
				assertEquals(task.getEnd(), gantt.wheelZoomDate(visible, 110), "fractional finish");
				scale.edgeX = 199.75;
				assertEquals(start, gantt.wheelZoomDate(visible, 110), "fractional start");
				scale.edgeX = 200;
				assertEquals(scale.toTime(110), gantt.wheelZoomDate(visible, 110), "touching right only");
				scale.edgeX = 130;
				assertEquals(start, gantt.wheelZoomDate(visible, 115), "visible row");
				visible.y = 200;
				assertEquals(scale.toTime(115), gantt.wheelZoomDate(visible, 115), "row outside viewport");
				visible.y = 0;
				scale.edgeX = 1.0e10;
				assertEquals(scale.toTime(115), gantt.wheelZoomDate(visible, 115), "beyond integer range");
			} finally {
				gantt.cleanUp();
				cache.close();
				reference.close();
			}
		});
	}

	private record ZoomFixture(Gantt gantt, CoordinatesConverter coord, JScrollPane pane, int viewX) { }

	/** A wide chart (range extended both ways) scrolled to {@code x}, wired to a synchronizer. */
	private static ZoomFixture scrolledFixture(Gantt gantt, int x) {
		CoordinatesConverter coord = new CoordinatesConverter(gantt.getProject());
		coord.extendViewBefore(400);
		coord.extendViewAfter(400);
		gantt.setCoord(coord);
		JScrollPane chartPane = chartPaneForTest(gantt);
		new Synchronizer().addSynchro(chartPane, new JScrollPane(new JPanel()), ScrollPaneSynchronizer.HORIZONTAL);
		gantt.synchronizeViewportSize();
		chartPane.getViewport().setViewPosition(new java.awt.Point(x, 0));
		int viewX = chartPane.getViewport().getViewPosition().x;
		assertTrue(viewX > 0 && Math.abs(viewX - x) <= 1,
			"test setup must be scrollable to " + x + " (view width " + chartPane.getViewport().getViewSize().width + ")");
		return new ZoomFixture(gantt, coord, chartPane, viewX);
	}

	private static void assertDateAtViewportOffset(ZoomFixture fixture, double date, int offset) {
		int newViewX = fixture.pane.getViewport().getViewPosition().x;
		int maxX = Math.max(0, fixture.pane.getViewport().getViewSize().width - fixture.pane.getViewport().getExtentSize().width);
		long expectedLeft = Math.round(fixture.coord.toX(date)) - offset;
		assertTrue(expectedLeft >= 0 && expectedLeft <= maxX,
			"test setup must avoid clamping, expected left " + expectedLeft + " max " + maxX);
		assertTrue(Math.abs(expectedLeft - newViewX) <= 1,
			"the anchored date must stay at viewport offset " + offset + " (expected left "
				+ expectedLeft + ", actual " + newViewX + ")");
	}

	/**
	 * #414: the Ctrl+wheel route must stop at both ends of the scale range instead of
	 * walking past them. The core manager clamps, but nothing exercised the physical
	 * wheel route at an end: the GUI fixtures deliberately pick a direction that is
	 * available, so a wheel handler that ignored the clamp would still pass them.
	 */
	@Test
	void ctrlWheelStopsAtBothScaleEndsWithoutChangingTheTimescale() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			CoordinatesConverter coord = new CoordinatesConverter(gantt.getProject());
			gantt.setCoord(coord);
			JScrollPane chartPane = chartPaneForTest(gantt);
			Synchronizer synchronizer = new Synchronizer();
			synchronizer.addSynchro(chartPane, new JScrollPane(new JPanel()), ScrollPaneSynchronizer.HORIZONTAL);
			var scales = coord.getTimescaleManager();

			int steps = 0;
			while (coord.canZoomOut() && steps++ < scales.getScaleCount() + 1)
				dispatchCtrlWheel(chartPane, gantt, 10, 1);
			assertFalse(coord.canZoomOut(), "repeated Ctrl+wheel down must reach the coarsest scale");
			int coarsest = scales.getCurrentScaleIndex();
			assertEquals(scales.getScaleCount() - 1, coarsest,
				"the coarsest scale must be the last configured scale index");
			java.awt.Point viewAtCoarsest = chartPane.getViewport().getViewPosition();
			dispatchCtrlWheel(chartPane, gantt, 10, 1);
			assertEquals(coarsest, scales.getCurrentScaleIndex(),
				"Ctrl+wheel down at the coarsest scale must not move the timescale");
			assertEquals(viewAtCoarsest, chartPane.getViewport().getViewPosition(),
				"a zoom request the timescale rejects must not re-anchor the viewport");

			steps = 0;
			while (coord.canZoomIn() && steps++ < scales.getScaleCount() + 1)
				dispatchCtrlWheel(chartPane, gantt, 10, -1);
			assertFalse(coord.canZoomIn(), "repeated Ctrl+wheel up must reach the finest scale");
			int finest = scales.getCurrentScaleIndex();
			dispatchCtrlWheel(chartPane, gantt, 10, -1);
			assertEquals(finest, scales.getCurrentScaleIndex(),
				"Ctrl+wheel up at the finest scale must not move the timescale");
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void plainWheelDoesNotZoomTheTimescale() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			CoordinatesConverter coord = new CoordinatesConverter(gantt.getProject());
			gantt.setCoord(coord);
			assertTrue(coord.canZoomOut(), "default scale must allow zooming out for the test to be meaningful");

			JScrollPane chartPane = chartPaneForTest(gantt);
			JScrollPane otherPane = new JScrollPane(new JPanel());
			Synchronizer synchronizer = new Synchronizer();
			synchronizer.addSynchro(chartPane, otherPane, ScrollPaneSynchronizer.HORIZONTAL);

			int before = coord.getTimescaleManager().getCurrentScaleIndex();
			MouseWheelEvent wheel = dispatchWheel(chartPane, gantt, 10, 0, 1);

			int after = coord.getTimescaleManager().getCurrentScaleIndex();
			assertTrue(after == before, "plain wheel must scroll, not zoom (scale index " + before + " -> " + after + ")");
		} finally {
			gantt.cleanUp();
		}
		});
	}

	@Test
	void plainWheelOnSynchronizedGanttAdvancesOnlyOneOwnerStep() {
		onEdt(() -> {
		Gantt gantt = newGantt();
		try {
			JScrollPane chartPane = chartPaneForTest(gantt);
			chartPane.setSize(300, 180);
			chartPane.doLayout();
			gantt.setSize(4000, 1200);
			chartPane.getViewport().setViewSize(new Dimension(4000, 1200));
			JScrollPane otherPane = new JScrollPane(new JPanel());
			Synchronizer synchronizer = new Synchronizer();
			int paneWheelListenersBefore = chartPane.getMouseWheelListeners().length;
			int ganttWheelListenersBefore = gantt.getMouseWheelListeners().length;
			synchronizer.addSynchro(chartPane, otherPane, ScrollPaneSynchronizer.HORIZONTAL);
			assertEquals(paneWheelListenersBefore + 1, chartPane.getMouseWheelListeners().length,
				"a synchronized scroll pane must have exactly one wheel controller");
			assertEquals(ganttWheelListenersBefore, gantt.getMouseWheelListeners().length,
				"the Gantt view must not own a duplicate wheel controller");

			JScrollBar vertical = chartPane.getVerticalScrollBar();
			int before = vertical.getValue();
			int oneOwnerStep = gantt.getRowHeight() * 5;
			MouseWheelEvent wheel = dispatchWheel(chartPane, gantt, 10, 0, 1);

			assertEquals(before + oneOwnerStep, vertical.getValue(),
				"plain Gantt wheel must be consumed by one vertical-scroll owner");
			assertTrue(wheel.isConsumed(), "the owning Gantt wheel route must consume the event");
		} finally {
			gantt.cleanUp();
		}
		});
	}

	private static void onEdt(Runnable action) {
		if (SwingUtilities.isEventDispatchThread()) {
			action.run();
			return;
		}
		try {
			SwingUtilities.invokeAndWait(action);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AssertionError("interrupted while running the Swing test on the EDT", interrupted);
		} catch (InvocationTargetException failure) {
			Throwable cause = failure.getCause();
			if (cause instanceof Error error)
				throw error;
			if (cause instanceof RuntimeException runtimeFailure)
				throw runtimeFailure;
			throw new AssertionError("Swing test failed on the EDT", cause);
		}
	}

	private static Gantt newGantt() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("wheel-zoom-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		// Keep the chart's time origin independent of wall-clock and host timezone.
		long projectStart = Instant.parse("2025-01-06T08:00:00Z").toEpochMilli();
		// The chart uses this as its visible time origin; no task schedule is calculated.
		project.setStart(projectStart);
		project.setEnd(projectStart + 30L * 24 * 60 * 60 * 1000);
		return new Gantt(project, "Gantt");
	}

	private static JScrollPane chartPaneForTest(Gantt gantt) {
		JScrollPane chartPane = new JScrollPane(gantt);
		// Realize a non-zero viewport so zoom anchoring is tested against the same
		// geometry as the production Gantt view. Without this, a zero-sized
		// viewport makes the result depend on JDK layout timing.
		chartPane.setSize(300, 400);
		chartPane.doLayout();
		gantt.synchronizeViewportSize();
		gantt.setSize(4000, 300);
		chartPane.getViewport().setViewSize(new Dimension(4000, 300));
		return chartPane;
	}

	private static void dispatchCtrlWheel(JScrollPane chartPane, Gantt gantt, int x, int rotation) {
		dispatchWheel(chartPane, gantt, x, InputEvent.CTRL_DOWN_MASK, rotation);
	}

	private static MouseWheelEvent dispatchWheel(JScrollPane chartPane, Gantt gantt, int x, int modifiers, int rotation) {
		java.awt.Point panePoint = SwingUtilities.convertPoint(gantt, x, 10, chartPane);
		MouseWheelEvent wheel = new MouseWheelEvent(chartPane, MouseEvent.MOUSE_WHEEL,
				System.currentTimeMillis(), modifiers, panePoint.x, panePoint.y, 0, false,
				MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, rotation);
		chartPane.dispatchEvent(wheel);
		return wheel;
	}

	private static boolean hasLocalBinding(javax.swing.InputMap inputMap, KeyStroke keyStroke) {
		KeyStroke[] keys = inputMap.keys();
		if (keys == null)
			return false;
		for (KeyStroke key : keys) {
			if (keyStroke.equals(key))
				return true;
		}
		return false;
	}
}
