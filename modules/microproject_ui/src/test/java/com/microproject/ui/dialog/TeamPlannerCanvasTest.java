/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.resource.TeamPlannerService;
import com.microproject.i18n.Messages;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Geometry and drag coverage for the Team Planner canvas. The resource names are painted by the scroll pane's row
 * header, so the canvas must place its bars from its own left edge and keep the drag day arithmetic unchanged.
 */
@ResourceLock(Resources.LOCALE)
class TeamPlannerCanvasTest {
	private static final long HOUR = 3_600_000L;

	@Test
	void utilizationIntegratesDatedCapacityAndWorkingTimeWithoutEditingTheProject() throws Exception {
		Fixture f = fixture();
		f.project.recalculate();
		var a = (com.microproject.model.assignment.Assignment) f.task.getAssignments().iterator().next();
		var r = (ResourceImpl) a.getResource();
		long day = com.microproject.util.DateTime.dayFloor(a.getStart());
		long nextDay = day + 24 * HOUR;
		long start = a.getStart(), finish = a.getEnd(), total = a.getWork(null);
		r.setMaximumUnits(1D);
		var closed = (com.microproject.model.availability.Availability) r.getAvailabilityTable().newValueObject(day + 13 * HOUR);
		closed.setMaximumUnits(0D);
		var restore = (com.microproject.model.availability.Availability) r.getAvailabilityTable().newValueObject(nextDay);
		restore.setMaximumUnits(1D);
		f.project.getUndoController().clear();
		f.project.setDirty(false); f.project.setGroupDirty(false);
		var row = new com.microproject.model.resource.ResourcePeriodUtilization(r);
		var exact = row.period(day + 8 * HOUR, day + 12 * HOUR);
		assertEquals(4 * HOUR, exact.workMillis());
		assertEquals(4 * HOUR, exact.capacityMillis());
		assertEquals("AT", exact.state().name());
		var closedBooked = row.period(day + 13 * HOUR, day + 17 * HOUR);
		assertEquals(4 * HOUR, closedBooked.workMillis());
		assertEquals(0L, closedBooked.capacityMillis());
		assertEquals("BOOKED_CLOSED", closedBooked.state().name());
		assertEquals("!", TeamPlannerHeatmap.value(closedBooked));
		var wholeDay = row.period(day, nextDay);
		assertEquals(8 * HOUR, wholeDay.workMillis());
		assertEquals(4 * HOUR, wholeDay.capacityMillis());
		assertEquals("OVER", wholeDay.state().name());
		var week = row.period(day, day + 7 * 24 * HOUR);
		assertEquals(36 * HOUR, week.capacityMillis(), "exclude weekends and integrate half a closed day");
		assertEquals(8 * HOUR, week.workMillis());
		assertEquals("UNDER", week.state().name());
		assertEquals("IDLE", row.period(nextDay, nextDay + 24 * HOUR).state().name());
		assertEquals("CLOSED", row.period(day + 12 * HOUR, day + 13 * HOUR).state().name());
		assertFalse(f.project.needsSaving());
		assertFalse(f.project.getUndoController().canUndo());
		assertEquals(start, a.getStart()); assertEquals(finish, a.getEnd()); assertEquals(total, a.getWork(null));
	}

	@Test
	void undistributedAndInactiveHoursAreNotInventedAsUtilization() {
		Fixture f = fixture();
		f.project.recalculate();
		var a = (com.microproject.model.assignment.Assignment) f.task.getAssignments().iterator().next();
		var r = a.getResource();
		long day = com.microproject.util.DateTime.dayFloor(a.getStart());
		a.restoreImportedAggregateWork(new com.microproject.model.assignment.Assignment.ImportedAggregateWork(8*HOUR, 0L, 8*HOUR, 8));
		assertEquals("UNKNOWN", new com.microproject.model.resource.ResourcePeriodUtilization(r).period(day, day + 24*HOUR).state().name());
		f.task.setInactiveTask(true);
		assertEquals("IDLE", new com.microproject.model.resource.ResourcePeriodUtilization(r).period(day, day + 24*HOUR).state().name());
	}

	@ParameterizedTest
	@ValueSource(strings = {"en-US", "ja-JP", "de-DE"})
	void visibleHeatCellAndKeyboardShareTheReadoutWithoutSelectingOrMovingTheBar(String language) throws Exception {
		try (var locale = LocaleOracleFixture.use(language)) {
			Fixture f = fixture();
			f.project.recalculate();
			TeamPlannerDialogBox.TeamPlannerCanvas view = canvas(f);
			long start = f.task.getStart(), finish = f.task.getEnd();
			SwingUtilities.invokeAndWait(() -> {
				view.setTimescale(TeamPlannerViewSettings.Timescale.DAYS);
				view.setSize(view.getPreferredSize());
				paint(view);
				int x = (int)Math.round((start - view.getTimelineStart()) / (double)(24 * HOUR) * view.getPixelsPerDay());
				String cell = view.getToolTipText(mouse(view, MouseEvent.MOUSE_MOVED, new Point(x, view.getHeight()-8)));
				assertNotNull(cell);
				assertTrue(cell.contains(locale.fullUtilization()) && cell.contains(locale.atCapacity()), cell);
				view.getActionMap().get("DOWN").actionPerformed(null);
				// A week starts on the locale's first weekday, not necessarily the task's start day.
				for (int i = 0; i < 7 && !cell.equals(view.getAccessibleContext().getAccessibleDescription()); i++)
					view.getActionMap().get("RIGHT").actionPerformed(null);
				assertEquals(cell, view.getAccessibleContext().getAccessibleDescription());
				assertTrue(view.selectedTasks().isEmpty());
				view.select(java.util.List.of(f.task));
				view.setTimescale(TeamPlannerViewSettings.Timescale.WEEKS);
				int weekX = (int)Math.round((start - view.getTimelineStart()) / (double)(24 * HOUR) * view.getPixelsPerDay());
				String week = view.getToolTipText(mouse(view, MouseEvent.MOUSE_MOVED, new Point(weekX, view.getHeight()-8)));
				assertNotNull(week);
				assertFalse(cell.equals(week), "week now denotes a different interval from the focused day");
				assertEquals(week, view.getAccessibleContext().getAccessibleDescription(), "no extra key press required");
				assertEquals(java.util.List.of(f.task), view.selectedTasks());
			});
			assertNotNull(findBar(view, "Planned work"));
			assertEquals(start, f.task.getStart()); assertEquals(finish, f.task.getEnd());
		}
	}


	/** A real resource with the localized placeholder's name must not disappear from the lane list. */
	@Test
	void unassignedLaneAndSameNamedResourceAreDistinctAndTheTooltipIsTranslated() throws Exception {
		Fixture fixture = fixture();
		String unassigned = Messages.getString("Text.Unassigned");
		int before = canvas(fixture).rows().size();
		ResourceImpl real = fixture.project.getResourcePool().newResourceInstance();
		real.setName(unassigned);
		fixture.project.getResourcePool().newResourceInstance().setName("Tester");
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		assertEquals(before + 2, canvas.rows().size());
		assertEquals(2, canvas.rows().stream().map(TeamPlannerService::displayName).filter(unassigned::equals).count());
		assertTrue(canvas.rows().getFirst() == ResourceImpl.getUnassignedInstance());
		assertEquals(1L, canvas.rows().stream().filter(row -> row == ResourceImpl.getUnassignedInstance()).count());
		assertTrue(canvas.rows().stream().anyMatch(row -> row == real));

		String tooltip = canvas.getToolTipText(mouse(canvas, MouseEvent.MOUSE_MOVED, findBar(canvas, "Planned work")));
		assertTrue(tooltip.contains(UsabilityStrings.text("team.tip.project") + " team-planner-canvas"), tooltip);
		assertTrue(tooltip.contains(com.microproject.options.EditOption.getInstance().getShortDateFormat().format(new java.util.Date(fixture.project.getStart()))), tooltip);
		assertTrue(tooltip.contains(java.text.MessageFormat.format(UsabilityStrings.text("team.tip.units"), 100)), tooltip);
	}

	@ParameterizedTest
	@ValueSource(doubles = {0.5D, 1D})
	void actualCanvasDragToSameNamedRealResourceUsesItsOwnCapacity(double capacity) throws Exception {
		Fixture f = fixture();
		ResourceImpl target = f.project.getResourcePool().newResourceInstance();
		target.setName(Messages.getString("Text.Unassigned"));
		target.setMaximumUnits(capacity);
		var source = ((com.microproject.model.assignment.Assignment) f.task.getAssignments().iterator().next()).getResource();
		var original = f.task.findAssignment(source);
		f.project.markSaved();
		f.project.getUndoController().clear();
		long start = f.task.getStart(), finish = f.task.getEnd();
		var settings = new TeamPlannerViewSettings();
		settings.setPreventOverallocation(true);
		var warnings = new java.util.ArrayList<String>();
		var holder = new TeamPlannerDialogBox.TeamPlannerCanvas[1];
		SwingUtilities.invokeAndWait(() -> {
			holder[0] = new TeamPlannerDialogBox.TeamPlannerCanvas(f.project, settings, () -> { },
				(parent, message) -> {
					assertTrue(parent == holder[0]);
					warnings.add(message);
				});
			holder[0].setSize(holder[0].getPreferredSize());
			paint(holder[0]);
		});
		var canvas = holder[0];
		int row = -1;
		for (int n = 0; n < canvas.rows().size(); n++)
			if (canvas.rows().get(n) == target) row = n;
		assertTrue(row > 0, "real resource must have a distinct lane");
		Point bar = findBar(canvas, "Planned work");
		assertNotNull(bar);
		Point drop = new Point(bar.x, canvas.rowTop(row) + 10);
		SwingUtilities.invokeAndWait(() -> {
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, bar));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, drop));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, drop));
		});
		if (capacity < 1D) {
			assertEquals(java.util.List.of("No slot without overallocation was found for the task"), warnings);
			assertTrue(f.task.findAssignment(source) == original);
			assertNull(f.task.findAssignment(target));
			assertFalse(f.project.getUndoController().canUndo());
			assertFalse(f.project.needsSaving());
		} else {
			assertTrue(warnings.isEmpty());
			assertNotNull(f.task.findAssignment(target));
			assertNull(f.task.findAssignment(source));
			assertTrue(f.project.getUndoController().canUndo());
			f.project.getUndoController().undo();
			assertNotNull(f.task.findAssignment(source));
			assertNull(f.task.findAssignment(target));
		}
		assertEquals(start, f.task.getStart());
		assertEquals(finish, f.task.getEnd());
	}

	@Test
	void actualCanvasDragCanUnassignAndPromoteAgainWithoutConfusingSameNamedLane() throws Exception {
		Fixture f = fixture();
		ResourceImpl target = f.project.getResourcePool().newResourceInstance();
		target.setName(Messages.getString("Text.Unassigned"));
		var source = ((com.microproject.model.assignment.Assignment) f.task.getAssignments().iterator().next()).getResource();
		var placeholder = ResourceImpl.getUnassignedInstance();
		var settings = new TeamPlannerViewSettings();
		settings.setPreventOverallocation(true);
		var warnings = new java.util.ArrayList<String>();
		var holder = new TeamPlannerDialogBox.TeamPlannerCanvas[1];
		SwingUtilities.invokeAndWait(() -> {
			holder[0] = new TeamPlannerDialogBox.TeamPlannerCanvas(f.project, settings, () -> { },
				(parent, message) -> warnings.add(message));
			holder[0].setSize(holder[0].getPreferredSize());
			paint(holder[0]);
		});
		var canvas = holder[0];
		assertTrue(canvas.rows().getFirst() == placeholder);
		long start = f.task.getStart(), finish = f.task.getEnd();
		f.project.getUndoController().clear();
		Point bar = findBar(canvas, "Planned work");
		assertNotNull(bar);
		Point unassigned = new Point(bar.x, canvas.rowTop(0) + 10);
		SwingUtilities.invokeAndWait(() -> {
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, bar));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, unassigned));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, unassigned));
			paint(canvas);
		});
		assertNotNull(f.task.findAssignment(placeholder));
		assertNull(f.task.findAssignment(source));
		assertNull(f.task.findAssignment(target));
		assertTrue(warnings.isEmpty());
		int row = -1;
		for (int n = 1; n < canvas.rows().size(); n++)
			if (canvas.rows().get(n) == target) row = n;
		assertTrue(row > 0);
		Point unassignedBar = findBar(canvas, "Planned work");
		assertNotNull(unassignedBar);
		Point assigned = new Point(unassignedBar.x, canvas.rowTop(row) + 10);
		SwingUtilities.invokeAndWait(() -> {
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, unassignedBar));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, assigned));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, assigned));
		});
		assertNotNull(f.task.findAssignment(target));
		assertNull(f.task.findAssignment(placeholder));
		assertTrue(warnings.isEmpty());
		assertEquals(start, f.task.getStart());
		assertEquals(finish, f.task.getEnd());
		f.project.getUndoController().undo();
		assertNotNull(f.task.findAssignment(placeholder));
		f.project.getUndoController().undo();
		assertNotNull(f.task.findAssignment(source));
		assertNull(f.task.findAssignment(target));
	}

	@Test
	void theNameOfAOneDayTaskIsReadableBesideItsBar() throws Exception {
		Fixture fixture = fixture();
		fixture.task.setName("");
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		SwingUtilities.invokeAndWait(() -> {
			BufferedImage without = image(canvas);
			fixture.task.setName("Planned work");
			canvas.reload();
			BufferedImage with = image(canvas);
			int first = Integer.MAX_VALUE, last = -1;
			for (int x = 0; x < with.getWidth(); x++)
				for (int y = 0; y < with.getHeight(); y++)
					if (with.getRGB(x, y) != without.getRGB(x, y)) { first = Math.min(first, x); last = Math.max(last, x); }
			int needed = canvas.getFontMetrics(com.microproject.ui.util.FlatUiSupport.uiFont()).stringWidth("Planned work");
			assertTrue(last - first >= needed - 4, "the visible name is " + (last - first) + " of " + needed + " pixels wide");
		});
	}

	/** #3594: refresh the same live canvas, its cached bar names and its stationary keyboard readout. */
	@ParameterizedTest
	@CsvSource({ "en-US,01", "ar-SA,٠١" })
	@ResourceLock(Resources.LOCALE)
	void privacyDisplayMasksBarsResourceColumnAndTooltipsAndRestoresThem(String tag, String index) throws Exception {
		// Generated task/resource labels use FORMAT digits; the single project label is not numbered dynamically.
		try (var ignored = LocaleOracleFixture.use(tag)) {
			Fixture fixture = fixture();
			fixture.project.recalculate();
			var assignment = (com.microproject.model.assignment.Assignment) fixture.task.getAssignments().iterator().next();
			var resource = (ResourceImpl) assignment.getResource();
			fixture.project.getUndoController().clear();
			fixture.project.setDirty(false);
			fixture.project.setGroupDirty(false);
			TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
			TeamPlannerDialogBox.TeamPlannerRowHeader header = new TeamPlannerDialogBox.TeamPlannerRowHeader(canvas);
			SwingUtilities.invokeAndWait(() -> {
				canvas.setTimescale(TeamPlannerViewSettings.Timescale.DAYS);
				canvas.select(java.util.List.of(fixture.task));
				canvas.getActionMap().get("DOWN").actionPerformed(null);
			});
			assertPlannerNames(fixture, canvas, header, "Planned work", "Engineer", "team-planner-canvas");
			try {
				assertTrue(com.microproject.ui.privacy.PrivacyDisplayMode.toggle(fixture.project));
				SwingUtilities.invokeAndWait(canvas::reload);
				assertPlannerNames(fixture, canvas, header, "Task " + index, "Resource " + index, "Project 01",
					"Planned work", "Engineer", "team-planner-canvas");
				assertEquals("Planned work", fixture.task.getName());
				assertEquals("Engineer", resource.getName());
				assertEquals("team-planner-canvas", fixture.project.getName());

				// A related project's task must obey this displayed project's mask,
				// even while its own project is unmasked.
				Fixture outside = fixture();
				outside.project.setName("another-project");
				outside.project.setFileName("C:/test-fixtures/another-project.mpo");
				outside.task.setName("Another confidential task");
				assertFalse(com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(outside.project));
				assertFalse("Another confidential task".equals(
					com.microproject.ui.privacy.PrivacyDisplayMode.taskName(fixture.project, outside.task)));
				assertEquals("Another confidential task",
					com.microproject.ui.privacy.PrivacyDisplayMode.taskName(outside.project, outside.task));
			} finally {
				com.microproject.ui.privacy.PrivacyDisplayMode.toggle(fixture.project);
				SwingUtilities.invokeAndWait(canvas::reload);
			}
			assertPlannerNames(fixture, canvas, header, "Planned work", "Engineer", "team-planner-canvas",
				"Task " + index, "Resource " + index, "Project 01");
			assertFalse(fixture.project.needsSaving());
			assertFalse(fixture.project.getUndoController().canUndo());
		}
	}

	private static void assertPlannerNames(Fixture fixture, TeamPlannerDialogBox.TeamPlannerCanvas canvas,
			TeamPlannerDialogBox.TeamPlannerRowHeader header, String task, String resource, String project,
			String... hidden) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			canvas.setSize(canvas.getPreferredSize());
			paint(canvas);
			assertEquals(task, canvas.names().values().stream().map(name -> String.join(" ", name.lines()))
				.findFirst().orElseThrow());
			header.setSize(20, canvas.getPreferredSize().height);
			String headerTip = header.getToolTipText(new MouseEvent(header, MouseEvent.MOUSE_MOVED, 0L, 0,
				5, canvas.rowTop(1) + 5, 0, false));
			assertNotNull(headerTip);
			assertTrue(headerTip.contains(resource), headerTip);
			String readout = canvas.getAccessibleContext().getAccessibleDescription();
			assertNotNull(readout);
			assertTrue(readout.contains(resource), readout);
			int x = (int)Math.round((fixture.task.getStart() - canvas.getTimelineStart())
				/ (double)(24 * HOUR) * canvas.getPixelsPerDay());
			String cell = canvas.getToolTipText(mouse(canvas, MouseEvent.MOUSE_MOVED, new Point(x, canvas.getHeight()-8)));
			assertNotNull(cell);
			assertTrue(cell.contains(resource), cell);
			for (String name : hidden) {
				assertFalse(headerTip.contains(name), headerTip);
				assertFalse(readout.contains(name), readout);
				assertFalse(cell.contains(name), cell);
			}
			assertEquals(java.util.List.of(fixture.task), canvas.selectedTasks());
		});
		Point bar = findBar(canvas, task);
		assertNotNull(bar, "the bar tooltip must name " + task);
		String tooltip = canvas.getToolTipText(mouse(canvas, MouseEvent.MOUSE_MOVED, bar));
		assertTrue(tooltip.contains(project), tooltip);
		for (String name : hidden) assertFalse(tooltip.contains(name), tooltip);
	}

	private static BufferedImage image(TeamPlannerDialogBox.TeamPlannerCanvas canvas) {
		BufferedImage image = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		canvas.printAll(graphics);
		graphics.dispose();
		return image;
	}

	@Test
	void theTimelineStartsAtTheCanvasLeftEdge() throws Exception {
		Fixture fixture = fixture();
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		Point bar = findBar(canvas, "Planned work");
		assertNotNull(bar, "the assignment bar must be painted on the canvas");
		int expectedX = (int) Math.round((fixture.task.getStart() - canvas.getTimelineStart())
			/ (double) (24L * 60L * 60L * 1000L) * canvas.getPixelsPerDay());
		assertTrue(Math.abs(bar.x - expectedX) <= 5,
			"the bar must begin at its date-based canvas position without the removed resource-column offset");
	}

	@Test
	void draggingABarMovesItByTheDraggedNumberOfDays() throws Exception {
		Fixture fixture = fixture();
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		Point bar = findBar(canvas, "Planned work");
		assertNotNull(bar, "the assignment bar must be painted on the canvas");
		long before = fixture.task.getStart();
		int pixels = 2 * canvas.getPixelsPerDay();
		SwingUtilities.invokeAndWait(() -> {
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, bar));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, new Point(bar.x + pixels, bar.y)));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, new Point(bar.x + pixels, bar.y)));
		});
		long expected = fixture.task.getEffectiveWorkCalendar()
			.add(before, 2L * CalendarOption.getInstance().getMillisPerDay(), false);
		assertEquals(expected, fixture.task.getStart(),
			"a two-day drag must move the bar by two working days, as it did before the resource column was split out");
	}

	/**
	 * Issue #1848: a one-day drag moves the bar by one working day of the task's calendar, not by the
	 * application-wide 8 hours. On a 09:00-15:00 calendar, Monday 09:00 dragged one day lands on Tuesday
	 * 09:00 (before the fix it landed on Tuesday 11:00); an 8-hour calendar keeps its old result.
	 */
	@ParameterizedTest(name = "{0}:00-{1}:00")
	@CsvSource({ "9, 15", "8, 16" })
	void draggingOneDayMovesByOneWorkingDayOfTheTaskCalendar(int startHour, int endHour) throws Exception {
		Fixture fixture = fixture();
		long hour = 60L * 60L * 1000L;
		long hoursPerDay = endHour - startHour;
		fixture.task.setWorkCalendar(calendar(fixture.project, startHour, endHour));
		long monday = com.microproject.util.DateTime.calendarInstance(2030, java.util.Calendar.JUNE, 3).getTimeInMillis();
		long mondayStart = monday + startHour * hour;
		fixture.task.setDuration(hoursPerDay * hour);
		fixture.task.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayStart);
		fixture.project.recalculate();
		assertEquals(mondayStart, fixture.task.getStart());
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		Point bar = findBar(canvas, "Planned work");
		assertNotNull(bar, "the assignment bar must be painted on the canvas");
		int pixels = canvas.getPixelsPerDay();
		SwingUtilities.invokeAndWait(() -> {
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, bar));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, new Point(bar.x + pixels, bar.y)));
			canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, new Point(bar.x + pixels, bar.y)));
		});
		assertEquals(mondayStart + 24L * hour, fixture.task.getStart(),
			"a one-day drag moves Monday " + startHour + ":00 to Tuesday " + startHour + ":00");
		SwingUtilities.invokeAndWait(() -> paint(canvas));
		Point moved = findBar(canvas, "Planned work");
		assertNotNull(moved, "the moved bar must be painted again");
		int expectedX = (int) Math.round((fixture.task.getStart() - canvas.getTimelineStart())
			/ (double) (24L * hour) * canvas.getPixelsPerDay());
		assertTrue(Math.abs(moved.x - expectedX) <= 5,
			"the repainted bar must sit at the moved start: x=" + moved.x + ", expected " + expectedX);
	}

	/** A drag to the left moves back by whole working days of the task calendar. */
	@ParameterizedTest(name = "{0}:00-{1}:00")
	@CsvSource({ "9, 15", "8, 16" })
	void draggingBackOneDayMovesToThePreviousWorkingDay(int startHour, int endHour) {
		Fixture fixture = fixture();
		long hour = 60L * 60L * 1000L;
		fixture.task.setWorkCalendar(calendar(fixture.project, startHour, endHour));
		long monday = com.microproject.util.DateTime.calendarInstance(2030, java.util.Calendar.JUNE, 3).getTimeInMillis();
		long mondayStart = monday + startHour * hour;
		fixture.task.setManualDates(mondayStart, mondayStart + (endHour - startHour) * hour);
		assertEquals(mondayStart - 3L * 24L * hour, TeamPlannerDialogBox.TeamPlannerCanvas.dayDragStart(fixture.task, -1),
			"one day back from Monday " + startHour + ":00 is the previous Friday " + startHour + ":00");
		assertEquals(mondayStart + 24L * hour, TeamPlannerDialogBox.TeamPlannerCanvas.dayDragStart(fixture.task, 1));
	}

	private static com.microproject.model.calendar.WorkingCalendar calendar(Project project, int startHour, int endHour) {
		com.microproject.model.calendar.WorkingCalendar calendar =
			com.microproject.model.calendar.WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		calendar.setName("Team planner drag " + startHour + "-" + endHour);
		for (int weekDay = 0; weekDay < 7; weekDay++) {
			com.microproject.model.calendar.WorkDay derived = calendar.getDerivedWeekDay(weekDay);
			if (derived == null || !derived.isWorking())
				continue;
			com.microproject.model.calendar.WorkingHours hours = new com.microproject.model.calendar.WorkingHours();
			try {
				hours.setInterval(0, com.microproject.model.calendar.WorkingHours.hourTime(startHour),
					com.microproject.model.calendar.WorkingHours.hourTime(endHour));
			} catch (Exception exception) {
				throw new IllegalStateException(exception);
			}
			com.microproject.model.calendar.WorkDay workDay = new com.microproject.model.calendar.WorkDay();
			workDay.setWorkingHours(hours);
			try {
				calendar.setWeekDay(weekDay, workDay);
			} catch (Exception exception) {
				throw new IllegalStateException(exception);
			}
		}
		return calendar;
	}

	@Test
	void weeklyTickUsesTheGanttDayOfMonthLabel() {
		long start = java.time.LocalDate.of(2000, 1, 3).atStartOfDay(java.time.ZoneOffset.UTC)
			.toInstant().toEpochMilli();
		assertEquals("03", TeamPlannerDialogBox.TeamPlannerCanvas.timescaleLabel(start,
			TeamPlannerViewSettings.Timescale.WEEKS));
	}

	@Test
	void theTwoDateTiersShareOneThinGanttGridLine() throws Exception {
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture());
		SwingUtilities.invokeAndWait(() -> {
			TeamPlannerDialogBox.TeamPlannerDateHeader header = new TeamPlannerDialogBox.TeamPlannerDateHeader(canvas);
			int height = header.getPreferredSize().height;
			header.setSize(240, height);
			BufferedImage image = new BufferedImage(240, height, BufferedImage.TYPE_INT_ARGB);
			Graphics2D graphics = image.createGraphics();
			try {
				header.paint(graphics);
			} finally {
				graphics.dispose();
			}
			int grid = com.microproject.ui.util.FlatUiSupport.ganttHeaderGridColor().getRGB();
			int x = 17;
			assertEquals(grid, image.getRGB(x, height / 2));
			assertTrue(grid != image.getRGB(x, height / 2 - 1));
			assertTrue(grid != image.getRGB(x, height / 2 + 1));
			assertEquals(grid, image.getRGB(x, height - 1));
			assertTrue(grid != image.getRGB(x, height - 2));
		});
	}

	/** The View tab's Timescale unit fixes the day width and the two date-header bands. */
	@Test
	void choosingATimeUnitChangesTheDayWidthAndTheHeaderBands() throws Exception {
		Fixture fixture = fixture();
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		assertEquals(TeamPlannerViewSettings.Timescale.WEEKS.getPixelsPerDay(), canvas.getPixelsPerDay(),
			"the planner opens at its default week scale");
		assertArrayEquals(new TeamPlannerViewSettings.Timescale[] {
			TeamPlannerViewSettings.Timescale.MONTHS, TeamPlannerViewSettings.Timescale.WEEKS }, canvas.headerUnits());

		SwingUtilities.invokeAndWait(() -> canvas.setTimescale(TeamPlannerViewSettings.Timescale.HOURS));
		assertEquals(TeamPlannerViewSettings.Timescale.HOURS.getPixelsPerDay(), canvas.getPixelsPerDay(),
			"a finer unit must widen each day, as the toolbar slider used to do");
		assertArrayEquals(new TeamPlannerViewSettings.Timescale[] {
			TeamPlannerViewSettings.Timescale.DAYS, TeamPlannerViewSettings.Timescale.HOURS }, canvas.headerUnits(),
			"the header must show the selected unit below the one coarser than it");
	}

	/** Zoom In and Zoom Out move one unit step and stop at the finest and coarsest units. */
	@Test
	void zoomMovesOneUnitAndStopsAtTheEnds() throws Exception {
		Fixture fixture = fixture();
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		SwingUtilities.invokeAndWait(() -> {
			canvas.setTimescale(TeamPlannerViewSettings.Timescale.DAYS);
			canvas.zoomIn();
		});
		assertEquals(TeamPlannerViewSettings.Timescale.HOURS, canvas.getTimescale());
		assertFalse(canvas.canZoomIn(), "Zoom In must be disabled at the finest unit");
		SwingUtilities.invokeAndWait(canvas::zoomIn);
		assertEquals(TeamPlannerViewSettings.Timescale.HOURS, canvas.getTimescale(), "Zoom In must stay at the finest unit");

		SwingUtilities.invokeAndWait(() -> {
			canvas.setTimescale(TeamPlannerViewSettings.Timescale.QUARTERS);
			canvas.zoomOut();
		});
		assertEquals(TeamPlannerViewSettings.Timescale.YEARS, canvas.getTimescale());
		assertFalse(canvas.canZoomOut(), "Zoom Out must be disabled at the coarsest unit");
		SwingUtilities.invokeAndWait(canvas::zoomOut);
		assertEquals(TeamPlannerViewSettings.Timescale.YEARS, canvas.getTimescale(), "Zoom Out must stay at the coarsest unit");
	}

	/** The finest supported scale must not cut off dates beyond the old fixed 100,000 px canvas cap. */
	@Test
	void hourlyTimescaleKeepsTheFullLongProjectInTheScrollableExtent() throws Exception {
		Fixture fixture = fixture();
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		SwingUtilities.invokeAndWait(() -> {
			fixture.task.setDuration(250L * 24L * 60L * 60L * 1000L);
			canvas.reload();
			canvas.setTimescale(TeamPlannerViewSettings.Timescale.HOURS);
		});

		assertTrue(canvas.getPreferredSize().width > 120_000,
			"the horizontal scroll extent must include a task 250 days after the timeline start at 480 px/day; actual width="
				+ canvas.getPreferredSize().width);
	}

	@Test
	void partialPeriodLabelsStartAtTheVisibleHeaderEdge() {
		assertEquals(3, TeamPlannerDialogBox.TeamPlannerCanvas.visibleLabelStartX(-40));
		assertEquals(18, TeamPlannerDialogBox.TeamPlannerCanvas.visibleLabelStartX(15));
	}

	@ParameterizedTest
	@CsvSource({
		"HOURS, 2024-02-29T17:00:00Z, 2024-02-29T18:00:00Z, 2024-02-29T18:36:27.123Z",
		"DAYS, 2024-02-29T00:00:00Z, 2024-03-01T00:00:00Z, 2024-03-01T00:00:00Z",
		"WEEKS, 2024-02-25T00:00:00Z, 2024-03-03T00:00:00Z, 2024-03-07T00:00:00Z",
		"MONTHS, 2024-02-01T00:00:00Z, 2024-03-01T00:00:00Z, 2024-03-29T00:00:00Z",
		"QUARTERS, 2024-01-01T00:00:00Z, 2024-04-01T00:00:00Z, 2024-05-29T00:00:00Z",
		"YEARS, 2024-01-01T00:00:00Z, 2025-01-01T00:00:00Z, 2025-02-28T00:00:00Z"
	})
	void allPlannerPeriodsKeepTheirExactBoundariesAndAgreeWithGanttScale(
			TeamPlannerViewSettings.Timescale unit, String start, String next, String nonAlignedNext) {
		var previousLocale = java.util.Locale.getDefault();
		var previousTimeZone = java.util.TimeZone.getDefault();
		try {
			java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Sao_Paulo"));
			long input = epoch("2024-02-29T17:36:27.123Z");
			var gantt = new com.microproject.timescale.TimeScale();
			gantt.setCalendarField1(unit.calendarField());
			gantt.setNumber1(unit.calendarAmount());
			for (var locale : java.util.List.of(java.util.Locale.US, java.util.Locale.JAPAN, java.util.Locale.GERMANY)) {
				java.util.Locale.setDefault(locale);
				// Germany starts the week on Monday; other units keep the same UTC boundaries.
				boolean monday = unit == TeamPlannerViewSettings.Timescale.WEEKS
					&& locale.equals(java.util.Locale.GERMANY);
				long expectedStart = epoch(monday ? "2024-02-26T00:00:00Z" : start);
				long expectedNext = epoch(monday ? "2024-03-04T00:00:00Z" : next);
				long plannerStart = TeamPlannerDialogBox.TeamPlannerCanvas.timescaleStart(input, unit);
				assertEquals(expectedStart, plannerStart, locale + " " + unit);
				assertEquals(expectedNext, TeamPlannerDialogBox.TeamPlannerCanvas.nextTimescaleStart(plannerStart, unit));
				assertEquals(expectedNext, TeamPlannerDialogBox.TeamPlannerCanvas.timescaleStart(expectedNext, unit));
				assertEquals(expectedStart, TeamPlannerDialogBox.TeamPlannerCanvas.timescaleStart(expectedNext - 1, unit));
				assertEquals(expectedStart, gantt.floor1(input));
				assertEquals(expectedNext, gantt.increment1(plannerStart));
				assertEquals(epoch(nonAlignedNext), TeamPlannerDialogBox.TeamPlannerCanvas.nextTimescaleStart(input, unit),
					"preserve existing unaligned-call semantics, not only aligned rendering");
			}
		} finally {
			java.util.Locale.setDefault(previousLocale);
			java.util.TimeZone.setDefault(previousTimeZone);
		}
	}

	private static long epoch(String value) {
		return java.time.Instant.parse(value).toEpochMilli();
	}

	@Test
	void projectClockPeriodsRemainAtPlanMidnightAcrossTheHostsMidnightGap() {
		java.util.TimeZone previous = java.util.TimeZone.getDefault();
		try {
			java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Sao_Paulo"));
			java.time.ZoneId zone = java.time.ZoneOffset.UTC;
			long skippedMidnightDay = java.time.LocalDate.of(2018, 11, 4)
				.atStartOfDay(zone).toInstant().toEpochMilli();
			long nextDayStart = java.time.LocalDate.of(2018, 11, 5)
				.atStartOfDay(zone).toInstant().toEpochMilli();
			long followingDayStart = java.time.LocalDate.of(2018, 11, 6)
				.atStartOfDay(zone).toInstant().toEpochMilli();

			assertEquals(nextDayStart, TeamPlannerDialogBox.TeamPlannerCanvas.nextTimescaleStart(
				skippedMidnightDay, TeamPlannerViewSettings.Timescale.DAYS));
			assertEquals(followingDayStart, TeamPlannerDialogBox.TeamPlannerCanvas.nextTimescaleStart(
				nextDayStart, TeamPlannerViewSettings.Timescale.DAYS));
		} finally {
			java.util.TimeZone.setDefault(previous);
		}
	}

	@Test
	void shortenedResourceNameHasAFullNameTooltipAndAFittingNameDoesNot() throws Exception {
		Fixture fixture = fixture();
		String fullName = "<html>設計と品質管理の担当グループ";
		fixture.project.getResourcePool().getResourceList().stream()
			.filter(resource -> "Engineer".equals(resource.getName())).findFirst().orElseThrow().setName(fullName);
		TeamPlannerDialogBox.TeamPlannerCanvas canvas = canvas(fixture);
		TeamPlannerDialogBox.TeamPlannerRowHeader rowHeader = new TeamPlannerDialogBox.TeamPlannerRowHeader(canvas);
		int row = 0;
		for (int index = 0; index < canvas.rows().size(); index++) {
			if (fullName.equals(TeamPlannerService.displayName(canvas.rows().get(index)))) row = index;
		}
		int y = canvas.rowTop(row) + 5;
		SwingUtilities.invokeAndWait(() -> {
			rowHeader.setSize(100, canvas.getPreferredSize().height);
			assertEquals("<html>&lt;html&gt;設計と品質管理の担当グループ</html>", rowHeader.getToolTipText(new MouseEvent(rowHeader, MouseEvent.MOUSE_MOVED,
				System.currentTimeMillis(), 0, 10, y, 0, false)));
			rowHeader.setSize(1000, canvas.getPreferredSize().height);
			assertNull(rowHeader.getToolTipText(new MouseEvent(rowHeader, MouseEvent.MOUSE_MOVED,
				System.currentTimeMillis(), 0, 10, y, 0, false)));
		});
	}

	private static TeamPlannerDialogBox.TeamPlannerCanvas canvas(Fixture fixture) throws Exception {
		TeamPlannerDialogBox.TeamPlannerCanvas[] canvas = new TeamPlannerDialogBox.TeamPlannerCanvas[1];
		SwingUtilities.invokeAndWait(() -> {
			canvas[0] = new TeamPlannerDialogBox.TeamPlannerCanvas(
				fixture.project, new TeamPlannerViewSettings(), () -> { });
			canvas[0].setSize(canvas[0].getPreferredSize());
			paint(canvas[0]);
		});
		return canvas[0];
	}

	private static void paint(TeamPlannerDialogBox.TeamPlannerCanvas canvas) {
		BufferedImage image = new BufferedImage(Math.max(1, canvas.getWidth()), Math.max(1, canvas.getHeight()),
			BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		try {
			canvas.printAll(graphics);
		} finally {
			graphics.dispose();
		}
	}

	private static Point findBar(TeamPlannerDialogBox.TeamPlannerCanvas canvas, String expected) throws Exception {
		Point[] result = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			for (int y = 0; y < canvas.getHeight() && result[0] == null; y += 5) {
				for (int x = 0; x < canvas.getWidth(); x += 5) {
					String tooltip = canvas.getToolTipText(new MouseEvent(canvas, MouseEvent.MOUSE_MOVED,
						System.currentTimeMillis(), 0, x, y, 0, false));
					if (tooltip != null && tooltip.contains(expected)) {
						result[0] = new Point(x, y);
						return;
					}
				}
			}
		});
		return result[0];
	}

	private static MouseEvent mouse(TeamPlannerDialogBox.TeamPlannerCanvas canvas, int id, Point point) {
		return new MouseEvent(canvas, id, System.currentTimeMillis(), 0, point.x, point.y, 1, false,
			MouseEvent.BUTTON1);
	}

	private static Fixture fixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("team-planner-canvas", undo), undo);
		project.initialize(false, false);
		// #1831: start on a fixed Monday so the bar geometry and drags do not depend on the run date's weekday.
		project.setStartDate(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.JANUARY, 5)
			.getTimeInMillis());
		project.setName("team-planner-canvas");
		project.setFileName("C:/test-fixtures/team-planner-canvas.mpo");
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName("Engineer");
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Planned work");
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, TeamPlannerCanvasTest.class);
		return new Fixture(project, task);
	}

	private record Fixture(Project project, NormalTask task) { }
}
