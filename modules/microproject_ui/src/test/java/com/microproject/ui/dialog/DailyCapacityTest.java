/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

@ResourceLock(Resources.LOCALE)
class DailyCapacityTest {
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@CsvSource({"en-US,Work,Work Availability,Overallocation,Remaining Availability,h",
		"ja-JP,作業時間,稼働可能時間,割り当て超過,残りの稼働可能時間,時間",
		"de-DE,Arbeit,Arbeitsverfügbarkeit,Überlastung,Restverfügbarkeit,h"})
	void dayCellsReportExactHoursWithoutChangingTheScheduleOrSelection(String language, String work,
			String available, String excess, String spare, String h) throws Exception {
		try (var ignored = LocaleOracleFixture.use(language)) {
			SwingUtilities.invokeAndWait(() -> {
				var undo = new DataFactoryUndoController();
				var pool = ResourcePool.createRourcePool("daily-capacity", undo);
				var project = Project.createProject(pool, undo);
				try {
					project.initialize(false, false);
					project.setStart(MONDAY);
					project.setStartConstraint(MONDAY);
					ResourceImpl resource = pool.newResourceInstance();
					resource.setName("Engineer " + "Einsatzplanung ".repeat(18));
					var calendar = WorkingCalendar.getStandardBasedInstance();
					long tuesday = DateTime.nextDay(DateTime.dayFloor(MONDAY));
					var holiday = new WorkDay(tuesday, tuesday);
					holiday.getWorkingHours().setNonWorking();
					calendar.addOrReplaceException(holiday);
					resource.setWorkCalendar(calendar);
					// A task explicitly working through this resource's Tuesday holiday books hours against zero capacity.
					var task = assign(project, resource, 16);
					assign(project, resource, 2);
					project.recalculate();
					long start = task.getStart(), end = task.getEnd();
					undo.clear();
					project.setDirty(false);
					project.setGroupDirty(false);
					var settings = new TeamPlannerViewSettings();
					settings.setTimescale(TeamPlannerViewSettings.Timescale.DAYS);
					var canvas = new TeamPlannerDialogBox.TeamPlannerCanvas(project, settings, () -> {});
					var status = TeamPlannerDialogBox.capacityReadout(canvas);
					var text = (javax.swing.JTextArea)status.getViewport().getView();
					canvas.select(List.of(task));
					canvas.setSize(canvas.getPreferredSize());
					int x = (int) ((DateTime.dayFloor(MONDAY) - canvas.getTimelineStart()) / 86_400_000L
						* canvas.getPixelsPerDay()) + 2;
					int[] reloads={0}; canvas.setReloadListener(()->reloads[0]++);
					for (int day = 0; day < 3; day++) {
						var click = new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, 0, 0,
							x + day * canvas.getPixelsPerDay(), canvas.getHeight() - 8, 1, false, MouseEvent.BUTTON1);
						canvas.dispatchEvent(click);
						canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, 0, 0, click.getX(),
							click.getY(), 1, false, MouseEvent.BUTTON1));
						String actual = canvas.getAccessibleContext().getAccessibleDescription();
						assertEquals(actual, text.getText());
						assertEquals(canvas.getToolTipText(click), actual);
						assertNotNull(actual);
						assertTrue(actual.contains(work + ": " + new int[]{10, 8, 0}[day] + h), actual);
						assertTrue(actual.contains(available + ": " + new int[]{8, 0, 8}[day] + h), actual);
						assertTrue(actual.contains((day < 2 ? excess : spare) + ": " + new int[]{2, 8, 8}[day] + h), actual);
						assertEquals(List.of(task), canvas.selectedTasks());
					}
					assertEquals(0,reloads[0],"Inspecting a heat cell does not reload the schedule or its geometry");
					// With a long localized label at a narrow viewport the last line remains reachable:
					// inspect the actual geometry, not the text model alone.
					for (int width : new int[]{260, 275, 284}) {
						status.setSize(width, 46);
						status.doLayout();
						status.getViewport().doLayout();
						status.doLayout();
						status.getViewport().doLayout();
						try {
							var last = text.modelToView2D(text.getText().length()).getBounds();
							assertTrue(last.y > status.getViewport().getExtentSize().height);
							status.getVerticalScrollBar().setValue(status.getVerticalScrollBar().getMaximum());
							assertTrue(status.getViewport().getViewRect().contains(last),
								() -> status.getViewport().getViewRect() + " does not reach " + last);
						} catch (javax.swing.text.BadLocationException e) { throw new AssertionError(e); }
					}
					assertEquals(start, task.getStart());
					assertEquals(end, task.getEnd());
					assertFalse(undo.canUndo());
					assertFalse(project.needsSaving());
				} finally {
					project.dispose();
				}
			});
		}
	}

	private static NormalTask assign(Project p, ResourceImpl r, int hours) {
		var t = (NormalTask)p.createLocalTaskNode(null).getImpl();
		t.getCurrentSchedule().setStart(MONDAY);
		t.setDuration(hours * HOUR);
		t.setWorkCalendar(WorkingCalendar.getStandardBasedInstance());
		t.setIgnoreResourceCalendar(true);
		AssignmentService.getInstance().newAssignment(t, r, 1D, 0L, DailyCapacityTest.class);
		return t;
	}
}
