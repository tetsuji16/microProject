/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JViewport;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.NormalTask;
import com.microproject.options.CalendarOption;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.ui.view.views.GanttView;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

class GanttInitialDisplayTest {
	@Test
	void initialProjectStartRemainsVisibleAfterFirstSplitResize() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture()) {
			GanttView view = fx.frame.getGanttView();
			HeadlessDocumentFixture.onEdt(() -> {
				view.reinitialize();
				view.setSize(0, 0);
				JViewport viewport = findScrollPane(view).getViewport();
				viewport.setExtentSize(new Dimension(499, 400));
				viewport.setViewSize(new Dimension(510, 400));
				view.fitProjectRangeOnInitialDisplay();
			});
			HeadlessDocumentFixture.onEdt(() -> { });
			HeadlessDocumentFixture.onEdt(() -> {
				findScrollPane(view).getViewport().setExtentSize(new Dimension(252, 400));
				view.setSize(1010, 600);
				view.doLayout();
			});
			HeadlessDocumentFixture.onEdt(() -> {
				view.doLayout();
				findScrollPane(view).doLayout();
			});
			HeadlessDocumentFixture.onEdt(() -> { });
			HeadlessDocumentFixture.onEdt(() -> {
				var visible = view.getVisibleDateRange();
				assertTrue(visible.start() <= fx.project.getStart() && visible.end() >= fx.project.getEnd(),
					"project range must remain in the initial viewport; visible=" + visible);
			});
		}
	}

	@Test
	void pendingInitialFitDoesNotOverrideRestoredWorkspace() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture()) {
			GanttView ganttView = fx.frame.getGanttView();
			ScaledScrollPane pane = findScrollPane(ganttView);
			JViewport viewport = pane.getViewport();
			long start = fx.project.getStart();
			long finish = fx.project.getEnd();
			int taskCount = fx.project.getTasks().size();
			boolean canUndo = fx.undo.canUndo();
			AtomicReference<Point> restoredPosition = new AtomicReference<>();

			HeadlessDocumentFixture.onEdt(() -> {
				viewport.setExtentSize(new Dimension(499, 400));
				viewport.setViewSize(new Dimension(4_000, 400));
				viewport.setViewPosition(new Point(620, 0));
				WorkspaceSetting saved = ganttView.createWorkspace(SavableToWorkspace.PERSIST);
				viewport.setViewPosition(new Point(0, 0));
				ganttView.fitProjectRangeOnInitialDisplay();
				ganttView.restoreWorkspace(saved, SavableToWorkspace.PERSIST);
				restoredPosition.set(viewport.getViewPosition());
			});
			HeadlessDocumentFixture.onEdt(() -> { });

			HeadlessDocumentFixture.onEdt(() -> {
				assertAll(
					() -> assertEquals(restoredPosition.get(), viewport.getViewPosition(),
						"the queued initial fit must not replace the restored viewport position"),
					() -> assertEquals(start, fx.project.getStart()),
					() -> assertEquals(finish, fx.project.getEnd()),
					() -> assertEquals(taskCount, fx.project.getTasks().size()),
					() -> assertEquals(canUndo, fx.undo.canUndo()));
			});
		}
	}

	@Test
	void restoredWorkspaceKeepsLeftEdgeThroughInitialSplitWidthChange() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture()) {
			GanttView ganttView = fx.frame.getGanttView();
			ScaledScrollPane pane = findScrollPane(ganttView);
			JViewport viewport = pane.getViewport();
			AtomicReference<Double> savedLeftDate = new AtomicReference<>();
			AtomicReference<Double> onePixelInMillis = new AtomicReference<>();

			HeadlessDocumentFixture.onEdt(() -> {
				viewport.setViewSize(new Dimension(4_000, 400));
				viewport.setExtentSize(new Dimension(0, 400));
				viewport.setViewPosition(new Point(620, 0));
				WorkspaceSetting saved = ganttView.createWorkspace(SavableToWorkspace.PERSIST);
				savedLeftDate.set(fx.frame.getCoord().toTime(viewport.getViewPosition().x));
				onePixelInMillis.set(Math.abs(fx.frame.getCoord().toTime(621) - savedLeftDate.get()));
				viewport.setViewPosition(new Point(0, 0));
				ganttView.restoreWorkspace(saved, SavableToWorkspace.PERSIST);
			});
			HeadlessDocumentFixture.onEdt(() -> { });

			HeadlessDocumentFixture.onEdt(() -> {
				viewport.setExtentSize(new Dimension(499, 400));
				viewport.setExtentSize(new Dimension(252, 400));
			});
			HeadlessDocumentFixture.onEdt(() -> { });

			HeadlessDocumentFixture.onEdt(() -> {
				double finalLeftDate = fx.frame.getCoord().toTime(viewport.getViewPosition().x);
				assertTrue(Math.abs(finalLeftDate - savedLeftDate.get()) <= onePixelInMillis.get(),
					"the saved left-edge date must survive initial split layout; saved=" + savedLeftDate.get()
							+ ", final=" + finalLeftDate + ", position=" + viewport.getViewPosition());
			});
		}
	}

	@Test
	void manualViewportChangeWinsBeforeLayoutCompletionAndLaterResizeKeepsTheLeftEdge() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture()) {
			GanttView ganttView = fx.frame.getGanttView();
			ScaledScrollPane pane = findScrollPane(ganttView);
			JViewport viewport = pane.getViewport();
			AtomicReference<Point> manualPosition = new AtomicReference<>();
			AtomicReference<Integer> manualScale = new AtomicReference<>();

			HeadlessDocumentFixture.onEdt(() -> {
				viewport.setViewSize(new Dimension(4_000, 400));
				viewport.setExtentSize(new Dimension(0, 400));
				viewport.setViewPosition(new Point(620, 0));
				WorkspaceSetting saved = ganttView.createWorkspace(SavableToWorkspace.PERSIST);
				viewport.setViewPosition(new Point(0, 0));
				ganttView.restoreWorkspace(saved, SavableToWorkspace.PERSIST);
				fx.frame.doZoomIn();
				viewport.setViewPosition(new Point(800, 0));
				manualPosition.set(viewport.getViewPosition());
				manualScale.set(fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex());
			});
			HeadlessDocumentFixture.onEdt(() -> {
				viewport.setExtentSize(new Dimension(499, 400));
				viewport.setExtentSize(new Dimension(252, 400));
			});
			HeadlessDocumentFixture.onEdt(() -> { });

			HeadlessDocumentFixture.onEdt(() -> {
				assertEquals(manualPosition.get(), viewport.getViewPosition(),
					"layout completion must not replace a user zoom and scroll made during restoration");
				assertEquals(manualScale.get(), fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex(),
					"layout completion must not replace a user zoom made during restoration");
				double leftBeforeResize = fx.frame.getCoord().toTime(viewport.getViewPosition().x);
				viewport.setExtentSize(new Dimension(236, 400));
				double leftAfterResize = fx.frame.getCoord().toTime(viewport.getViewPosition().x);
				double onePixel = Math.abs(fx.frame.getCoord().toTime(viewport.getViewPosition().x + 1)
					- fx.frame.getCoord().toTime(viewport.getViewPosition().x));
				assertTrue(Math.abs(leftAfterResize - leftBeforeResize) <= onePixel,
					"a resize after initial restoration must keep the current left-edge date");
			});
		}
	}

	@Test
	void pendingInitialFitDoesNotOverrideExplicitZoomAndManualScroll() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture()) {
			GanttView ganttView = fx.frame.getGanttView();
			ScaledScrollPane pane = findScrollPane(ganttView);
			JViewport viewport = pane.getViewport();
			long start = fx.project.getStart();
			long finish = fx.project.getEnd();
			int taskCount = fx.project.getTasks().size();
			boolean canUndo = fx.undo.canUndo();
			double zoomBefore = fx.frame.getCoord().getWidth();
			AtomicReference<Point> manualPosition = new AtomicReference<>();
			AtomicReference<Double> manualZoom = new AtomicReference<>();

			HeadlessDocumentFixture.onEdt(() -> {
				viewport.setExtentSize(new Dimension(499, 400));
				viewport.setViewSize(new Dimension(4_000, 400));
				ganttView.fitProjectRangeOnInitialDisplay();
				fx.frame.doZoomIn();
				viewport.setViewPosition(new Point(720, 0));
				manualPosition.set(viewport.getViewPosition());
				manualZoom.set(fx.frame.getCoord().getWidth());
			});
			HeadlessDocumentFixture.onEdt(() -> { });

			HeadlessDocumentFixture.onEdt(() -> {
				assertAll(
					() -> assertEquals(manualPosition.get(), viewport.getViewPosition(),
						"the queued initial fit must not replace a later manual scroll"),
					() -> assertEquals(manualZoom.get(), fx.frame.getCoord().getWidth(),
						"the queued initial fit must not replace the explicit zoom"),
					() -> assertTrue(manualZoom.get() > zoomBefore,
						"the explicit zoom operation must have changed the timeline scale"),
					() -> assertEquals(start, fx.project.getStart()),
					() -> assertEquals(finish, fx.project.getEnd()),
					() -> assertEquals(taskCount, fx.project.getTasks().size()),
					() -> assertEquals(canUndo, fx.undo.canUndo()));
			});
		}
	}

	@Test
	void pendingInitialFitDoesNotOverrideScrollbarDrag() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture()) {
			GanttView view = fx.frame.getGanttView();
			ScaledScrollPane pane = findScrollPane(view);
			AtomicReference<Point> position = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				JViewport viewport = pane.getViewport();
				viewport.setExtentSize(new Dimension(499, 400));
				viewport.setViewSize(new Dimension(4_000, 400));
				view.fitProjectRangeOnInitialDisplay();
				pane.getHorizontalScrollBar().setValueIsAdjusting(true);
				pane.getHorizontalScrollBar().setValue(720);
				pane.getHorizontalScrollBar().setValueIsAdjusting(false);
				position.set(viewport.getViewPosition());
				assertTrue(position.get().x > 0, "the scrollbar drag must move the timeline");
			});
			HeadlessDocumentFixture.onEdt(() -> { });
			HeadlessDocumentFixture.onEdt(() -> assertEquals(position.get(), pane.getViewport().getViewPosition(),
				"the queued initial fit must not replace a scrollbar drag"));
		}
	}

	@Test
	void openedProjectWithoutSavedViewShowsEveryBarAndTheTextRightOfIt() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("Design", "Release")) {
			GanttView view = fx.frame.getGanttView();
			HeadlessDocumentFixture.onEdt(() -> {
				lengthen(fx, 0, 10);
				lengthen(fx, 1, 30);
				assignLongNamedResource(fx, fx.task(1));
			});
			long[] datesBefore = dates(fx);

			openWithInitialFit(view);

			HeadlessDocumentFixture.onEdt(() -> {
				JViewport viewport = findScrollPane(view).getViewport();
				var coord = fx.frame.getCoord();
				int left = viewport.getViewPosition().x;
				int right = left + viewport.getExtentSize().width;
				double labelRight = view.getGantt().barLabelRightEdge(viewport.getExtentSize().width, time -> coord.toX(time));
				assertTrue(labelRight > coord.toX(fx.project.getEnd()), "the sample must have text right of its last bar");
				assertAll(
					() -> assertTrue(coord.toX(fx.project.getStart()) - left >= 8, "blank space before the first bar"),
					() -> assertTrue(labelRight <= right, "text right of the last bar must be visible: "
							+ labelRight + " > " + right),
					() -> assertArrayEquals(datesBefore, dates(fx), "fitting the view must not reschedule"));
			});
		}
	}

	@Test
	void projectWithoutTasksShowsAtLeastTwoWeeksFromItsStart() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture()) {
			GanttView view = fx.frame.getGanttView();

			openWithInitialFit(view);

			HeadlessDocumentFixture.onEdt(() -> {
				var visible = view.getVisibleDateRange();
				assertTrue(visible.start() <= fx.project.getStart(), "the project start must be visible: " + visible);
				assertTrue(visible.end() - fx.project.getStart() >= 14 * DAY,
						"at least two weeks must be visible: " + visible);
			});
		}
	}

	@Test
	void tasksAddedBeyondTheViewAreFittedUntilTheUserZooms() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			GanttView view = fx.frame.getGanttView();
			openWithInitialFit(view);
			JViewport viewport = findScrollPane(view).getViewport();
			AtomicReference<Point> position = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> position.set(viewport.getViewPosition()));
			int fittedScale = fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex();

			HeadlessDocumentFixture.onEdt(() -> addTask(fx, 2));
			settle();
			HeadlessDocumentFixture.onEdt(() -> {
				assertEquals(position.get(), viewport.getViewPosition(), "a task inside the view must not move it");
				assertEquals(fittedScale, fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex());
			});

			HeadlessDocumentFixture.onEdt(() -> addTask(fx, 120));
			settle();
			HeadlessDocumentFixture.onEdt(() -> {
				var visible = view.getVisibleDateRange();
				assertTrue(visible.start() <= fx.project.getStart() && visible.end() >= fx.project.getEnd(),
						"a task added beyond the view must be fitted: " + visible);
				view.zoomIn();
				viewport.setViewPosition(new Point(0, 0));
				position.set(viewport.getViewPosition());
			});
			int userScale = fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex();

			HeadlessDocumentFixture.onEdt(() -> addTask(fx, 400));
			settle();
			HeadlessDocumentFixture.onEdt(() -> {
				assertEquals(userScale, fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex(),
						"the user's scale must stay");
				assertTrue(view.getVisibleDateRange().end() < fx.project.getEnd(), "the view must not refit again");
			});
		}
	}

	@Test
	void savedScaleAndPositionSurviveReopeningAndLaterTasks() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			GanttView view = fx.frame.getGanttView();
			JViewport viewport = findScrollPane(view).getViewport();
			openWithInitialFit(view);
			AtomicReference<WorkspaceSetting> saved = new AtomicReference<>();
			AtomicReference<Point> position = new AtomicReference<>();
			AtomicReference<Integer> scale = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				view.zoomOut();
				viewport.setViewPosition(new Point(40, 0));
				saved.set(fx.frame.createWorkspace(SavableToWorkspace.PERSIST));
				position.set(viewport.getViewPosition());
				scale.set(fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex());
				view.fitProjectRangeOnInitialDisplay();
				fx.frame.restoreWorkspace(saved.get(), SavableToWorkspace.PERSIST);
			});
			settle();
			HeadlessDocumentFixture.onEdt(() -> addTask(fx, 400));
			settle();
			HeadlessDocumentFixture.onEdt(() -> {
				assertEquals(position.get(), viewport.getViewPosition(), "saved position");
				assertEquals(scale.get(), fx.frame.getCoord().getTimescaleManager().getCurrentScaleIndex(), "saved scale");
			});
		}
	}

	private static final long DAY = 86_400_000L;

	private static void openWithInitialFit(GanttView view) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> {
			view.setSize(1010, 600);
			view.doLayout();
		});
		settle();
		HeadlessDocumentFixture.onEdt(() -> {
			JViewport viewport = findScrollPane(view).getViewport();
			viewport.setExtentSize(new Dimension(499, 400));
			viewport.setViewSize(new Dimension(20_000, 400));
			view.fitProjectRangeOnInitialDisplay();
		});
		settle();
	}

	private static void settle() throws Exception {
		for (int i = 0; i < 3; i++)
			HeadlessDocumentFixture.onEdt(() -> { });
	}

	private static void lengthen(HeadlessDocumentFixture fx, int index, int days) {
		fx.task(index).setDuration(days * CalendarOption.getInstance().getMillisPerDay());
		fx.project.recalculate();
	}

	private static void addTask(HeadlessDocumentFixture fx, int workingDays) {
		NormalTask task = fx.project.createScriptedTask();
		task.setName("Added " + workingDays);
		task.setDuration(workingDays * CalendarOption.getInstance().getMillisPerDay());
		fx.project.recalculate();
	}

	private static void assignLongNamedResource(HeadlessDocumentFixture fx, NormalTask task) {
		var resource = fx.project.getResourcePool().newResourceInstance();
		resource.setName("A resource with a long name");
		AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, fx);
		fx.project.recalculate();
	}

	private static long[] dates(HeadlessDocumentFixture fx) {
		return fx.project.getTasks().stream()
				.flatMap(task -> java.util.stream.Stream.of(((NormalTask) task).getStart(), ((NormalTask) task).getEnd()))
				.mapToLong(Long::longValue).toArray();
	}

	private static ScaledScrollPane findScrollPane(Container container) {
		for (Component child : container.getComponents()) {
			if (child instanceof ScaledScrollPane pane)
				return pane;
			if (child instanceof Container nested) {
				ScaledScrollPane pane = findScrollPane(nested);
				if (pane != null)
					return pane;
			}
		}
		return null;
	}
}
