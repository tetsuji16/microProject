/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.timescale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Point;

import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.model.task.Project;
import com.microproject.timescale.TimeScaleEvent;
import com.microproject.timescale.TimeScaleListener;
import com.microproject.undo.DataFactoryUndoController;

class ScaledScrollPaneTest {
	@Test
	void zoomAndUnrelatedScheduleNotificationsKeepTheDisplayRange() {
		var undoController = new DataFactoryUndoController();
		var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-test", undoController);
		var project = Project.createProject(resourcePool, undoController);
		var coord = new CoordinatesConverter(project);
		coord.extendViewBefore(30);
		coord.extendViewAfter(30);
		long origin = coord.getOrigin();
		long end = coord.getEnd();

		coord.zoomIn();
		coord.zoomOut();
		coord.zoomReset();
		coord.scheduleChanged(new ScheduleEvent(project, ScheduleEvent.SCHEDULE));
		coord.scheduleChanged(new ScheduleEvent(project, null));

		assertEquals(origin, coord.getOrigin());
		assertEquals(end, coord.getEnd());
	}

	@Test
	void timeAxisShowsPreciseHorizontalScrollButtonsOnly() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		CoordinatesConverter coordinates = new CoordinatesConverter(project);
		ScaledScrollPane scrollPane = new ScaledScrollPane(new TestScaledComponent(coordinates), coordinates, null, 10);

		assertEquals(Boolean.TRUE, scrollPane.getHorizontalScrollBar().getClientProperty("JScrollBar.showButtons"));
		assertNull(scrollPane.getVerticalScrollBar().getClientProperty("JScrollBar.showButtons"));
	}

	@Test
	void creatingTheScrollPaneDoesNotTreatItsInitialScrollbarLayoutAsEdgeNavigation() {
		var undoController = new DataFactoryUndoController();
		var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-test", undoController);
		var project = Project.createProject(resourcePool, undoController);
		var coordinates = new CoordinatesConverter(project);
		long origin = coordinates.getOrigin();
		long end = coordinates.getEnd();

		new ScaledScrollPane(new TestScaledComponent(coordinates), coordinates, null, 10);

		assertEquals(origin, coordinates.getOrigin());
		assertEquals(end, coordinates.getEnd());
	}

	@Test
	void originChangeKeepsTheVisibleLeftDateAnchored() throws Exception {
		SwingUtilities.invokeAndWait(() -> assertOriginChangeKeepsLeftDateAnchored(200));
	}

	@Test
	void originChangeAfterAScaleChangeRestoresTheLeftDateWithTheCurrentScale() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-scale-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var pane = new ScaledScrollPane(new TestScaledComponent(coord), coord, null, 20);
			pane.setSize(400, 300);
			pane.doLayout();
			JViewport viewport = pane.getViewport();
			viewport.setViewSize(new Dimension(8_000, 300));
			coord.zoomOut();
			viewport.setViewPosition(new Point(300, 0));
			double leftDateBefore = coord.toTime(300);

			coord.extendViewBefore(20);

			double leftDateAfter = coord.toTime(viewport.getViewPosition().x);
			double onePixel = Math.abs(coord.toTime(301) - coord.toTime(300));
			assertTrue(Math.abs(leftDateAfter - leftDateBefore) <= onePixel,
				"the left-edge date must be restored through the current scale (before="
						+ leftDateBefore + ", after=" + leftDateAfter + ")");
		});
	}

	@Test
	void optedInResizePreservesLeftEdgeDateAndVerticalPosition() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-left-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var pane = new ScaledScrollPane(new TestScaledComponent(coord), coord, null, 20);
			JViewport viewport = pane.getViewport();
			viewport.setViewSize(new Dimension(4_000, 300));
			viewport.setExtentSize(new Dimension(500, 200));
			viewport.setViewPosition(new Point(300, 35));
			pane.preserveLeftDateOnWidthResize();
			double leftDateBefore = coord.toTime(viewport.getViewPosition().x);
			double onePixel = Math.abs(coord.toTime(301) - coord.toTime(300));

			viewport.setExtentSize(new Dimension(236, 200));
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"narrowing must preserve the left-edge date");
			viewport.setExtentSize(new Dimension(900, 200));
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"widening must preserve the left-edge date");
			assertEquals(35, viewport.getViewPosition().y,
				"preserving the horizontal time anchor must retain the vertical viewport position");

			var defaultPane = new ScaledScrollPane(new TestScaledComponent(coord), coord, null, 20);
			JViewport defaultViewport = defaultPane.getViewport();
			defaultViewport.setViewSize(new Dimension(4_000, 300));
			defaultViewport.setExtentSize(new Dimension(500, 200));
			defaultViewport.setViewPosition(new Point(300, 0));
			defaultViewport.setExtentSize(new Dimension(236, 200));
			assertEquals(300, defaultViewport.getViewPosition().x,
				"other time-scaled views must keep the existing default resize behavior");
		});
	}

	/** Issue #1576: a divider or window width change after scrolling must not move the left-edge date. */
	@Test
	void widthChangesAfterHorizontalScrollKeepTheLeftEdgeDate() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-1576-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var pane = new ScaledScrollPane(new TestScaledComponent(coord), coord, null, 20);
			JViewport viewport = pane.getViewport();
			viewport.setViewSize(new Dimension(4_000, 300));
			viewport.setExtentSize(new Dimension(828, 200));
			pane.preserveLeftDateOnWidthResize();
			viewport.setViewPosition(new Point(133, 0));
			double leftDateBefore = coord.toTime(viewport.getViewPosition().x);
			double onePixel = Math.abs(coord.toTime(134) - coord.toTime(133));

			viewport.setExtentSize(new Dimension(978, 200));
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"widening the viewport moved the left-edge date (x=" + viewport.getViewPosition().x + ")");
			viewport.setExtentSize(new Dimension(500, 200));
			viewport.setExtentSize(new Dimension(828, 200));
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"narrowing and widening moved the left-edge date (x=" + viewport.getViewPosition().x + ")");
		});
	}

	/**
	 * Issue #1126: the Gantt chart resizes its view from the same time-scale
	 * notification, after this pane has handled it. The left-edge date must not be
	 * lost to the view width of the previous range.
	 */
	@Test
	void originChangeKeepsTheLeftDateWhenTheViewGrowsAfterThePaneIsNotified() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-stale-width-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.preserveLeftDateOnWidthResize();
			pane.deferLeftDatePreservationUntilLayoutComplete();
			pane.setSize(400, 300);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();
			double onePixel = Math.abs(coord.toTime(1) - coord.toTime(0));
			assertTrue(viewport.getViewSize().width > viewport.getExtentSize().width, "the chart must be scrollable");

			double leftDateBefore = coord.toTime(viewport.getViewPosition().x);
			for (int edit = 0; edit < 20; edit++) {
				// A later finish date, as produced by editing a duration in the task table.
				coord.ensureRangeIncludes(coord.getEnd() + 86_400_000L, 0);
				pane.validate();
			}
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"schedule growth must not pan the chart");

			// Far enough that the position needs more room than the previous view width had.
			coord.extendViewBefore(120);
			pane.validate();
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"a large origin change must keep the left-edge date (x=" + viewport.getViewPosition().x
						+ ", view width=" + viewport.getViewSize().width + ")");
			pane.completeInitialLayout();

			// A later user scroll is not pulled back to the restored date.
			int scrolledX = viewport.getViewPosition().x + 100;
			viewport.setViewPosition(new Point(scrolledX, 0));
			coord.ensureRangeIncludes(coord.getEnd() + 86_400_000L, 0);
			pane.validate();
			assertEquals(scrolledX, viewport.getViewPosition().x);
		});
	}

	/** A usage view widens the shared time axis, may extend it, and narrows it again when it closes (#3036). */
	@Test
	void scaleChangesOfTheSharedTimeAxisKeepTheLeftDateAndTheRange() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-shared-axis-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.setSize(400, 300);
			coord.extendViewBefore(60);
			coord.extendViewAfter(60);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();
			pane.scrollToViewX(300);
			double leftDate = coord.toTime(300);
			double onePixel = coord.toTime(1) - coord.toTime(0);
			double dayWidth = coord.toW(86_400_000d);

			for (int round = 1; round <= 3; round++) {
				coord.toggleMinWidth(false);
				pane.validate();
				assertTrue(coord.toW(86_400_000d) > dayWidth, "the usage scale must be wider");
				assertEquals(leftDate, coord.toTime(viewport.getViewPosition().x), onePixel, "wider scale, round " + round);
				coord.extendViewBefore(30);
				pane.validate();
				long origin = coord.getOrigin();
				long end = coord.getEnd();
				coord.toggleMinWidth(true);
				pane.validate();
				assertEquals(leftDate, coord.toTime(viewport.getViewPosition().x), onePixel, "normal scale, round " + round);
				assertEquals(origin, coord.getOrigin(), "a scale change must not extend the range");
				assertEquals(end, coord.getEnd(), "a scale change must not extend the range");
			}
		});
	}

	@Test
	void deferredResizePreservationKeepsClampedOriginRestoreRetry() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-deferred-clamp-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.preserveLeftDateOnWidthResize();
			pane.deferLeftDatePreservationUntilLayoutComplete();
			pane.setSize(400, 300);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();
			component.resizeOnTimeScaleChange = false;
			int oldViewWidth = viewport.getViewSize().width;
			int oldMaximum = Math.max(0, oldViewWidth - viewport.getExtentSize().width);
			viewport.setViewPosition(new Point(Math.max(0, oldMaximum - 1), 0));
			double leftDateBefore = coord.toTime(viewport.getViewPosition().x);
			double onePixel = Math.abs(coord.toTime(viewport.getViewPosition().x + 1) - leftDateBefore);

			coord.extendViewBefore(365);
			int unclampedTarget = (int) Math.round(coord.toX(leftDateBefore));
			assertTrue(viewport.getViewPosition().x < unclampedTarget,
				"the first restore must be clamped against the old view width before it grows (x="
						+ viewport.getViewPosition().x + ", target=" + unclampedTarget + ", oldMaximum=" + oldMaximum
						+ ", oldWidth=" + oldViewWidth + ", coordWidth=" + coord.getWidth() + ")");
			component.matchRange();

			double leftDateAfterRetry = coord.toTime(viewport.getViewPosition().x);
			assertTrue(Math.abs(leftDateAfterRetry - leftDateBefore) <= onePixel,
				"the deferred layout must still retry a clamped origin restore after the view grows");
			assertTrue(viewport.getViewPosition().x <= viewport.getViewSize().width - viewport.getExtentSize().width,
				"the retried position must remain inside the current scrollbar range");
		});
	}

	/**
	 * Opening a file restores the saved time range into a converter whose views
	 * already exist. They must follow it, and a later origin change must keep the
	 * date the user scrolled to afterwards.
	 */
	@Test
	void workspaceRestoreOfTheTimeRangeUpdatesExistingViews() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-workspace-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.setSize(400, 300);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();
			double onePixel = Math.abs(coord.toTime(1) - coord.toTime(0));

			var saved = (CoordinatesConverter.Workspace) coord.createWorkspace(0);
			saved.setOrigin(coord.getOrigin() - 200L * 86_400_000L);
			saved.setEnd(coord.getEnd() + 200L * 86_400_000L);
			double leftDateBefore = coord.toTime(viewport.getViewPosition().x);
			coord.restoreWorkspace(saved, 0);
			pane.validate();

			assertEquals((int) Math.ceil(coord.getWidth()), viewport.getViewSize().width,
				"the chart must be resized to the restored range");
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"restoring the range must not pan the chart");

			int scrolledX = viewport.getViewPosition().x + 150;
			viewport.setViewPosition(new Point(scrolledX, 0));
			double scrolledDate = coord.toTime(scrolledX);
			coord.extendViewBefore(30);
			pane.validate();
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - scrolledDate) <= onePixel,
				"a scroll made after the restore must survive the next origin change");
		});
	}

	/**
	 * Issue #1594: reopening an MPO restores the saved viewport position before the
	 * chart has grown to the restored range. The position must not be clamped to the
	 * narrower view, and the clamp must not be taken for the user reaching the edge.
	 */
	@Test
	void workspaceViewPositionSurvivesARestoreBeforeTheViewHasGrown() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-1594-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.preserveLeftDateOnWidthResize();
			pane.setSize(400, 300);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();

			// The saved range is wider than the one the new window starts with.
			var savedRange = (CoordinatesConverter.Workspace) coord.createWorkspace(0);
			savedRange.setEnd(coord.getEnd() + 400L * 86_400_000L);
			component.resizeOnTimeScaleChange = false;
			pane.deferLeftDatePreservationUntilLayoutComplete();
			coord.restoreWorkspace(savedRange, 0);
			long restoredEnd = coord.getEnd();
			int savedX = (int) Math.ceil(coord.getWidth()) - viewport.getExtentSize().width - 500;
			assertTrue(savedX > viewport.getViewSize().width - viewport.getExtentSize().width,
				"the saved position must lie beyond the view width before the chart grows");
			var saved = new ScaledScrollPane.Workspace();
			saved.viewPosition = new Point(savedX, 17);

			pane.restoreWorkspace(saved, 0);
			component.matchRange();
			pane.validate();
			pane.completeInitialLayout();

			assertEquals(savedX, viewport.getViewPosition().x,
				"the saved viewport position must survive the chart growing after the restore");
			assertEquals(restoredEnd, coord.getEnd(),
				"a clamped restore must not extend the range as if the user scrolled to the edge");

			int scrolledX = savedX - 200;
			viewport.setViewPosition(new Point(scrolledX, 0));
			assertEquals(scrolledX, viewport.getViewPosition().x,
				"a later user scroll must not be pulled back to the restored position");
		});
	}

	/**
	 * An explicit scroll made while a restored workspace position still waits for
	 * the chart to grow (#1594) replaces that position; the restore must not pull
	 * the view back to the saved date.
	 */
	@Test
	void anExplicitScrollReplacesAPendingWorkspaceRestore() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-workspace-scroll-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.preserveLeftDateOnWidthResize();
			pane.setSize(400, 300);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();

			var savedRange = (CoordinatesConverter.Workspace) coord.createWorkspace(0);
			savedRange.setEnd(coord.getEnd() + 400L * 86_400_000L);
			component.resizeOnTimeScaleChange = false;
			pane.deferLeftDatePreservationUntilLayoutComplete();
			coord.restoreWorkspace(savedRange, 0);
			int savedX = (int) Math.ceil(coord.getWidth()) - viewport.getExtentSize().width - 500;
			assertTrue(savedX > viewport.getViewSize().width - viewport.getExtentSize().width,
				"the saved position must lie beyond the view width before the chart grows");
			var saved = new ScaledScrollPane.Workspace();
			saved.viewPosition = new Point(savedX, 17);
			pane.restoreWorkspace(saved, 0);

			int target = 40;
			pane.scrollToViewX(target);
			component.matchRange();
			pane.validate();
			pane.completeInitialLayout();

			assertEquals(target, viewport.getViewPosition().x,
				"the pending workspace restore overrode the explicit scroll");
		});
	}

	/**
	 * Issue #1595: widening the viewport when the range ends before the new right
	 * edge must grow the range instead of moving the left-edge date.
	 */
	@Test
	void wideningPastTheEndOfTheRangeGrowsItAndKeepsTheLeftDate() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-1595-width-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.setSize(400, 300);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();
			viewport.setExtentSize(new Dimension(300, 200));
			pane.preserveLeftDateOnWidthResize();
			int maximum = Math.max(0, viewport.getViewSize().width - viewport.getExtentSize().width);
			// Short of the edge, so that scrolling does not already grow the range.
			viewport.setViewPosition(new Point(maximum - 60, 0));
			double leftDateBefore = coord.toTime(viewport.getViewPosition().x);
			double onePixel = Math.abs(coord.toTime(viewport.getViewPosition().x + 1) - leftDateBefore);
			long endBefore = coord.getEnd();

			viewport.setExtentSize(new Dimension(450, 200));

			assertTrue(coord.getEnd() > endBefore, "the range must grow to fill the wider viewport");
			assertTrue(Math.abs(coord.toTime(viewport.getViewPosition().x) - leftDateBefore) <= onePixel,
				"widening the viewport moved the left-edge date (x=" + viewport.getViewPosition().x + ", max=" + maximum
						+ ", view=" + viewport.getViewSize().width + ", extent=" + viewport.getExtentSize().width
						+ ", coordW=" + coord.getWidth() + ", expectedX=" + coord.toX(leftDateBefore) + ")");
		});
	}

	/**
	 * Issue #1595: a scroll made after an origin change, while the left-edge restore
	 * is still waiting for the view to grow, must not be undone by that restore.
	 */
	@Test
	void anExplicitScrollReplacesAPendingLeftEdgeRestore() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undoController = new DataFactoryUndoController();
			var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-1595-scroll-test", undoController);
			var project = Project.createProject(resourcePool, undoController);
			var coord = new CoordinatesConverter(project);
			var component = new SelfSizingScaledComponent();
			var pane = new ScaledScrollPane(component, coord, null, 20);
			pane.setSize(400, 300);
			component.matchRange();
			pane.validate();
			JViewport viewport = pane.getViewport();
			component.resizeOnTimeScaleChange = false;
			int maximum = Math.max(0, viewport.getViewSize().width - viewport.getExtentSize().width);
			viewport.setViewPosition(new Point(Math.max(0, maximum - 1), 0));
			double leftDateBefore = coord.toTime(viewport.getViewPosition().x);

			coord.extendViewBefore(365);
			assertTrue(viewport.getViewPosition().x < Math.round(coord.toX(leftDateBefore)),
				"the restore must still be waiting for the view to grow");
			int target = 40;
			pane.scrollToViewX(target);
			component.matchRange();
			pane.validate();

			assertEquals(target, viewport.getViewPosition().x,
				"the pending left-edge restore overrode the explicit scroll");
		});
	}

	private static void assertOriginChangeKeepsLeftDateAnchored(int initialX) {
		var undoController = new DataFactoryUndoController();
		var resourcePool = ResourcePool.createRourcePool("scaled-scroll-pane-test", undoController);
		var project = Project.createProject(resourcePool, undoController);
		var coord = new CoordinatesConverter(project);
		var pane = new ScaledScrollPane(new TestScaledComponent(coord), coord, null, 20);
		pane.setSize(400, 300);
		pane.doLayout();
		JViewport viewport = pane.getViewport();
		viewport.setViewSize(new Dimension(4_000, 300));
		viewport.setViewPosition(new Point(initialX, 0));
		int viewportXBefore = viewport.getViewPosition().x;
		double leftDateBefore = coord.toTime(viewportXBefore);
		long originBefore = coord.getOrigin();

			// This is the same origin change produced when an edit moves the
			// earliest scheduled task, and also exercises the leading-edge path.
		coord.extendViewBefore(10);

		double leftDateAfter = coord.toTime(viewport.getViewPosition().x);
		double onePixel = Math.abs(coord.toTime(viewportXBefore + 1) - coord.toTime(viewportXBefore));
		assertTrue(Math.abs(leftDateAfter - leftDateBefore) <= onePixel,
			"an origin change must preserve the visible left date (before="
					+ leftDateBefore + ", after=" + leftDateAfter + ", x="
					+ viewport.getViewPosition().x + ", viewportXBefore=" + viewportXBefore
					+ ", originBefore=" + originBefore
					+ ", originAfter=" + coord.getOrigin() + ", scaleOffsetBefore="
					+ coord.getTimescaleManager().getScale().toTime(initialX)
					+ ", scaleOffsetAfter=" + coord.getTimescaleManager().getScale()
							.toTime(viewport.getViewPosition().x) + ")");
	}

	/** Sizes its view to the date range from the time-scale notification, like the Gantt chart. */
	private static final class SelfSizingScaledComponent extends JPanel implements ScaledComponent, TimeScaleListener {
		private CoordinatesConverter coordinates;
		private boolean resizeOnTimeScaleChange = true;

		@Override
		public void setCoord(CoordinatesConverter coord) {
			coordinates = coord;
			coord.addTimeScaleListener(this);
		}

		@Override
		public CoordinatesConverter getCoord() {
			return coordinates;
		}

		@Override
		public void timeScaleChanged(TimeScaleEvent event) {
			if (resizeOnTimeScaleChange) matchRange();
		}

		void matchRange() {
			Dimension size = new Dimension((int) Math.ceil(coordinates.getWidth()), 300);
			setPreferredSize(size);
			if (getParent() instanceof JViewport viewport)
				viewport.setViewSize(size);
			revalidate();
		}
	}

	private static final class TestScaledComponent extends JPanel implements ScaledComponent {
		private CoordinatesConverter coordinates;

		private TestScaledComponent(CoordinatesConverter coordinates) {
			this.coordinates = coordinates;
		}

		@Override
		public void setCoord(CoordinatesConverter coord) {
			coordinates = coord;
		}

		@Override
		public CoordinatesConverter getCoord() {
			return coordinates;
		}
	}
}
