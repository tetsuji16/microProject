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
package com.microproject.ui.view.spreadsheet;

import static com.microproject.ui.testsupport.CalendarDocuments.october;
import static com.microproject.ui.testsupport.CalendarDocuments.openStaffed;
import static com.microproject.ui.testsupport.CalendarDocuments.projectCalendar;
import static com.microproject.ui.testsupport.CalendarDocuments.reopen;
import static com.microproject.ui.testsupport.CalendarDocuments.resource;
import static com.microproject.ui.testsupport.CalendarDocuments.works;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.DocumentCalendars;
import com.microproject.model.calendar.InvalidCalendarException;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.testsupport.CalendarDocuments.FileCalendar;
import com.microproject.ui.testsupport.ResourceCalendarRoute;

/** An edit of a resource changes that resource only, although its file lets it refer to the project's calendar. */
class ResourceCalendarOwnershipTest {
	private static final int TUESDAY = 3;
	private final String plan = "Plan " + UUID.randomUUID();
	private final String closed = "Tuesday closed " + UUID.randomUUID();

	/** #4117: the second resource, the project and another document keep their calendar and dates. */
	@ParameterizedTest
	@EnumSource(ResourceCalendarRoute.class)
	void baseCalendarOfOneResourceLeavesProjectAndNeighbourAlone(ResourceCalendarRoute route) throws Exception {
		Project other = openStaffed(new FileCalendar(1, plan, 0));
		Project edited = openStaffed(new FileCalendar(1, plan, 0), new FileCalendar(2, closed, TUESDAY));
		ResourceImpl ann = resource(edited, "Ann");
		WorkingCalendar shared = projectCalendar(edited);
		assertSame(shared, ann.getWorkCalendar(), "the file gives the resource no calendar of its own");
		assertStaff(edited, shared, 13);
		WorkingCalendar chosen = DocumentCalendars.named(edited, closed).get(0);
		for (WorkingCalendar calendar : List.of(shared, chosen)) CalendarService.getInstance().add(calendar); // as opening a file does
		edited.getUndoController().discardAllEdits();
		ResourceCalendarRoute.onEdt(() -> {
			route.choose(ann, closed);
			WorkingCalendar own = (WorkingCalendar) ann.getWorkCalendar();
			assertStaff(edited, shared, 14);
			assertSame(chosen, own.getBaseCalendar());
			assertEquals("Ann", own.getName());
			if (route.recordsHistory()) {
				edited.getUndoController().undo();
				assertSame(shared, ann.getWorkCalendar(), "Undo gives back the calendar of the project");
				assertStaff(edited, shared, 13);
				assertFalse(edited.getUndoController().canUndo(), "one choice is one step");
				edited.getUndoController().redo();
				assertSame(own, ann.getWorkCalendar());
				assertSame(chosen, own.getBaseCalendar());
				assertStaff(edited, shared, 14);
			}
			// A second change finds a calendar that is already the resource's own.
			route.choose(ann, plan);
			assertSame(own, ann.getWorkCalendar());
			assertSame(shared, own.getBaseCalendar());
			assertStaff(edited, shared, 13);
			route.choose(ann, closed);
			assertStaff(edited, shared, 14);
		});
		assertStaff(other, projectCalendar(other), 13);

		Project reopened = reopen(edited);
		assertSavedStaff(reopened, 14);
		assertSavedStaff(reopen(reopened), 14);
	}

	/** The documents of one pool share its resources, so the resource's own calendar counts in both of them. */
	@Test
	void everyDocumentOfTheSharedPoolSeesTheResourceAndKeepsItsProjectCalendar() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0), new FileCalendar(2, closed, TUESDAY));
		WorkingCalendar shared = projectCalendar(edited);
		for (WorkingCalendar calendar : List.of(shared, DocumentCalendars.named(edited, closed).get(0))) CalendarService.getInstance().add(calendar);
		ResourceImpl ann = resource(edited, "Ann");
		Project sharer = Project.createProject(edited.getResourcePool(), edited.getUndoController());
		edited.getResourcePool().addProject(sharer);
		sharer.initialize(false, false);
		sharer.setStartDate(october(12, 8));
		sharer.setWorkCalendar(shared);
		NormalTask booked = sharer.createScriptedTask();
		booked.setDuration(Duration.millis(16L * 3_600_000L));
		AssignmentService.getInstance().newAssignment(booked, ann, 1D, 0L, null, false);
		sharer.recalculate();
		assertEquals(new Date(october(13, 17)), new Date(booked.getEnd()));
		edited.getUndoController().discardAllEdits();
		ResourceCalendarRoute.onEdt(() -> {
			ResourceCalendarRoute.DIALOG.choose(ann, closed);
			assertEquals(new Date(october(14, 17)), new Date(booked.getEnd()));
			assertStaff(edited, shared, 14);
			assertSame(shared, sharer.getWorkCalendar());
			edited.getUndoController().undo();
			assertEquals(new Date(october(13, 17)), new Date(booked.getEnd()));
			assertSame(shared, ann.getWorkCalendar());
		});
	}

	@Test
	void failedCommandGivesBackTheSharedCalendarAndItsUsers() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0), new FileCalendar(2, closed, TUESDAY));
		WorkingCalendar shared = projectCalendar(edited);
		WorkingCalendar chosen = DocumentCalendars.named(edited, closed).get(0);
		ResourceImpl ann = resource(edited, "Ann");
		var users = shared.getObjectsUsing();
		assertTrue(users.contains(ann));
		NodeModel rows = edited.getResourcePool().getResourceOutline();
		edited.getUndoController().discardAllEdits();
		assertThrows(IllegalStateException.class, () -> edited.runModelCommand(applied -> {
			applied.run();
			rows.setFieldValue(ResourceCalendarRoute.FIELD, rows.search(ann), this, chosen, new FieldContext(), NodeModel.NORMAL);
			assertNotSame(shared, ann.getWorkCalendar());
			throw new IllegalStateException("injected failure after the edit");
		}, Boolean.TRUE::equals, unchanged -> Boolean.TRUE));
		assertSame(shared, ann.getWorkCalendar());
		assertEquals(users, shared.getObjectsUsing());
		assertFalse(edited.getUndoController().canUndo());
		assertStaff(edited, shared, 13);
	}

	/** An edit of the calendar itself is meant for all of its users, also after one of them got a calendar based on it. */
	@Test
	void editOfTheChosenBaseCalendarReachesTheResource() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0), new FileCalendar(2, closed, TUESDAY));
		WorkingCalendar shared = projectCalendar(edited);
		WorkingCalendar chosen = DocumentCalendars.named(edited, closed).get(0);
		ResourceImpl ann = resource(edited, "Ann");
		ResourceCalendarRoute.onEdt(() -> {
			choose(ann, chosen);
			assertStaff(edited, shared, 14);
			var staged = CalendarService.getInstance().makeScratchCopy(chosen);
			setWeekDayNonWorking(staged, 4);
			assertTrue(CalendarService.getInstance().commitCalendar(chosen, staged));
			assertDates(ann, 15);
			assertDates(resource(edited, "Ben"), 13);
			staged = CalendarService.getInstance().makeScratchCopy(shared);
			setWeekDayNonWorking(staged, TUESDAY);
			assertTrue(CalendarService.getInstance().commitCalendar(shared, staged));
			assertDates(ann, 15);
			assertDates(resource(edited, "Ben"), 14);
		});
	}

	/** A calendar that only resources share is copied, so the edited resource keeps the days off in it. */
	@Test
	void calendarSharedByResourcesOnlyIsCopiedWithItsDaysOff() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0), new FileCalendar(2, closed, TUESDAY));
		WorkingCalendar shared = projectCalendar(edited), chosen = DocumentCalendars.named(edited, closed).get(0);
		WorkingCalendar team = WorkingCalendar.getInstanceBasedOn(shared);
		team.setName("Team");
		CalendarService.getInstance().setDayNonWorking(team, october(14, 0));
		ResourceImpl ann = resource(edited, "Ann"), ben = resource(edited, "Ben");
		ann.setWorkCalendar(team);
		ben.setWorkCalendar(team);
		ResourceCalendarRoute.onEdt(() -> {
			choose(ann, chosen);
			assertDates(ann, 15);
			assertSame(team, ben.getWorkCalendar());
			assertSame(shared, team.getBaseCalendar());
			assertEquals("Team", team.getName());
			assertDates(ben, 13);
			// Ben is the only one left, so the calendar is his own now.
			choose(ben, chosen);
			assertSame(team, ben.getWorkCalendar());
			assertDates(ben, 15);
		});
	}

	/** An imported task does not register as a user of its calendar, but it is one. */
	@Test
	void calendarThatATaskAlsoUsesStaysAsItIs() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0), new FileCalendar(2, closed, TUESDAY));
		WorkingCalendar chosen = DocumentCalendars.named(edited, closed).get(0);
		WorkingCalendar own = WorkingCalendar.getInstanceBasedOn(projectCalendar(edited));
		own.setName("Task and Ann");
		ResourceImpl ann = resource(edited, "Ann");
		ann.setWorkCalendar(own);
		NormalTask second = (NormalTask) edited.findByUniqueId(10L);
		second.setWorkCalendar(own);
		ResourceCalendarRoute.onEdt(() -> {
			choose(ann, chosen);
			assertSame(own, second.getWorkCalendar());
			assertSame(projectCalendar(edited), own.getBaseCalendar());
			assertTrue(works(own, 13));
			assertDates(ann, 14);
			assertDates(resource(edited, "Ben"), 13);
		});
	}

	/** Recorded work stays where it was done; only the remaining work follows the new calendar. */
	@Test
	void recordedWorkOfTheResourceStaysAndOnlyRemainingWorkMoves() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0), new FileCalendar(2, closed, TUESDAY));
		WorkingCalendar chosen = DocumentCalendars.named(edited, closed).get(0);
		for (String name : List.of("Ann", "Ben")) task(resource(edited, name)).setPercentComplete(0.5D);
		edited.recalculate();
		ResourceCalendarRoute.onEdt(() -> {
			choose(resource(edited, "Ann"), chosen);
			assertHalfDone(edited, 14);
			edited.getUndoController().undo();
			assertHalfDone(edited, 13);
			edited.getUndoController().redo();
			assertHalfDone(edited, 14);
		});
		assertHalfDone(reopen(edited), 14);
	}

	private static void assertHalfDone(Project project, int lastDayOfAnn) {
		for (String name : List.of("Ann", "Ben")) {
			ResourceImpl resource = resource(project, name);
			NormalTask task = task(resource);
			assertEquals(new Date(october(12, 8)), new Date(task.getActualStart()), name);
			assertEquals(new Date(october(12, 17)), new Date(task.getStop()), name);
			assertEquals(8D, Duration.getValue(Duration.setAsTimeUnit(task.getActualWork(null), TimeUnit.HOURS)), 1e-9, name);
			assertDates(resource, "Ann".equals(name) ? lastDayOfAnn : 13);
		}
	}

	private static void choose(ResourceImpl resource, WorkingCalendar calendar) {
		NodeModel rows = resource.getResourcePool().getResourceOutline();
		try {
			rows.setFieldValue(ResourceCalendarRoute.FIELD, rows.search(resource), resource, calendar, new FieldContext(), NodeModel.NORMAL);
		} catch (FieldParseException refused) {
			throw new AssertionError(refused);
		}
	}

	private static void setWeekDayNonWorking(WorkingCalendar calendar, int day) {
		try {
			CalendarService.getInstance().setWeekDayNonWorking(calendar, day);
		} catch (InvalidCalendarException refused) {
			throw new AssertionError(refused);
		}
	}

	private static NormalTask task(ResourceImpl resource) {
		return (NormalTask) ((Assignment) resource.getAssignments().iterator().next()).getTask();
	}

	/** The expected dates follow from sixteen hours from Monday the 12th and the day that is closed, if any. */
	private void assertStaff(Project project, WorkingCalendar calendar, int lastDayOfAnn) {
		assertSame(calendar, projectCalendar(project));
		assertSame(calendar, resource(project, "Ben").getWorkCalendar());
		assertEquals(plan, calendar.getName());
		assertSame(CalendarService.getInstance().getStandardInstance(), calendar.getBaseCalendar());
		assertSavedStaff(project, lastDayOfAnn);
	}

	private static void assertSavedStaff(Project project, int lastDayOfAnn) {
		assertTrue(works(projectCalendar(project), 13));
		assertTrue(works((WorkingCalendar) resource(project, "Ben").getWorkCalendar(), 13));
		assertEquals(lastDayOfAnn == 13, works((WorkingCalendar) resource(project, "Ann").getWorkCalendar(), 13));
		project.recalculate();
		assertDates(resource(project, "Ann"), lastDayOfAnn);
		assertDates(resource(project, "Ben"), 13);
	}

	private static void assertDates(ResourceImpl resource, int lastDay) {
		Assignment assignment = (Assignment) resource.getAssignments().iterator().next();
		NormalTask task = task(resource);
		for (List<Long> dates : List.of(List.of(task.getStart(), task.getEnd()), List.of(assignment.getStart(), assignment.getEnd()))) {
			assertEquals(new Date(october(12, 8)), new Date(dates.get(0)), resource.getName());
			assertEquals(new Date(october(lastDay, 17)), new Date(dates.get(1)), resource.getName());
		}
	}
}
