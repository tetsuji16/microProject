/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Duration;
import com.microproject.model.time.ImmutableInterval;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.BaseCalendarChoicesFixture;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkWeek;
import com.microproject.model.calendar.WorkWeekPeriod;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.AssignmentDetailStateEdit;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

/** Actual work entered on a day without working time survives save and reopen (#4046). */
class NonworkingActualWorkRoundTripTest {
	private static final long HOUR = 3_600_000L;
	private static final long DAY = 24L * HOUR;
	private static final long MONDAY = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
	private static final long MIDNIGHT = MONDAY - 8L * HOUR;
	private static final String TASK = "Recorded on a holiday";
	private static final String OTHER = "Untouched";

	private enum Rest { PROJECT_HOLIDAY, TASK_HOLIDAY, RESOURCE_HOLIDAY, WORK_WEEK }

	@RegisterExtension
	final BaseCalendarChoicesFixture calendarChoices = new BaseCalendarChoicesFixture();

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	/** An edit posts its recalculation; without a UI that would run on another thread, unlike in the application. */
	@BeforeEach
	void dispatchOnTheEdt() {
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override
			public void invokeLater(Runnable task) {
				SwingUtilities.invokeLater(task);
			}

			@Override
			public boolean isDispatchThread() {
				return SwingUtilities.isEventDispatchThread();
			}
		});
	}

	@AfterEach
	void restoreDispatcher() throws Exception {
		SwingUtilities.invokeAndWait(() -> { });
		UiDispatch.setDispatcher(null);
	}

	/** Offsets count days from Monday; 5 is the weekend, which needs no exception. */
	@ParameterizedTest
	@CsvSource({ "PROJECT_HOLIDAY,2,1,2,false,8", "TASK_HOLIDAY,2,1,2,false,8", "RESOURCE_HOLIDAY,2,1,2,false,8",
		"WORK_WEEK,2,1,2,false,8", "RESOURCE_HOLIDAY,2,1,2,false,0", "PROJECT_HOLIDAY,2,1,8,false,8",
		"RESOURCE_HOLIDAY,1,2,2,false,8", "TASK_HOLIDAY,5,2,2,false,8", "TASK_HOLIDAY,2,1,2,true,8",
		"PROJECT_HOLIDAY,2,1,24,false,8", "RESOURCE_HOLIDAY,2,1,8,false,0", "PROJECT_HOLIDAY,2,1,2,false,0",
		"TASK_HOLIDAY,2,1,2,false,0" })
	void actualWorkOnANonworkingDayReopens(Rest rest, int offset, int days, int hours, boolean nonStop, int before,
			@TempDir Path directory) throws Exception {
		Project project = project(rest, offset, days);
		project.getCalendarOption().setAddedCalendarTimeIsNonStop(nonStop);
		com.microproject.options.CalendarOption.getInstance().setAddedCalendarTimeIsNonStop(nonStop);
		try {
			List<WorkingCalendar> choices = baseCalendars();
			if (before > 0) enter(project, 0, 1, before);
			enter(project, offset, days, hours);
			assertEquals(choices, baseCalendars(), "the private calendar is not offered as a base calendar");
			assertEquals(hours * HOUR, actual(assignment(project, TASK), offset, days), "the edit records the actual work");
			assertRoundTrip(project, offset, days, directory);
			assertNamed(baseCalendars());
		} finally {
			com.microproject.options.CalendarOption.getInstance().setAddedCalendarTimeIsNonStop(false);
		}
	}

	/** A recorded working day must not be moved by a later change to the plan calendar (#4109). */
	@Test
	void recordedMondayStaysMondayAfterTheResourceCalendarChanges(@TempDir Path directory) throws Exception {
		Project project = project(Rest.RESOURCE_HOLIDAY, 4, 1);
		enter(project, 0, 1, 8);
		WorkingCalendar calendar = onEdt(() -> (WorkingCalendar) assignment(project, TASK).getResource().getEffectiveWorkCalendar());
		// Prove the original day is working and the intended historical work is already recorded.
		onEdt(() -> {
			assertEquals(8 * HOUR, calendar.compare(MIDNIGHT + DAY, MIDNIGHT, false));
			assertRecordedMonday(project);
			return null;
		});
		var service = CalendarService.getInstance();
		onEdt(() -> {
			var staged = service.makeScratchCopy(calendar);
			staged.addOrReplaceException(new WorkDay(MIDNIGHT));
			assertEquals(8 * HOUR, calendar.compare(MIDNIGHT + DAY, MIDNIGHT, false),
				"preparing a calendar edit must not change its live definition");
			project.getUndoController().clear();
			assertEquals(true, service.commitCalendars(Map.of(calendar, staged), project.getUndoController().getEditSupport()));
			assertEquals(0L, calendar.compare(MIDNIGHT + DAY, MIDNIGHT, false), "live Monday now nonworking");
			return null;
		});
		recalculate(project);
		onEdt(() -> {
			assertRecordedMonday(project);
			var recorded = assignment(project, TASK);
			assertEquals(0L, recorded.remainingWork(MIDNIGHT, MIDNIGHT + DAY), "future work must not use historic Monday");
			assertEquals(8 * HOUR, recorded.remainingWork(MIDNIGHT + DAY, MIDNIGHT + 2 * DAY), "future Tuesday work");
			project.getUndoController().undo();
			assertRecordedMonday(project);
			assertEquals(8 * HOUR, calendar.compare(MIDNIGHT + DAY, MIDNIGHT, false));
			project.getUndoController().redo();
			assertRecordedMonday(project);
			assertEquals(0L, calendar.compare(MIDNIGHT + DAY, MIDNIGHT, false));
			return null;
		});
		Project current = project;
		for (int pass = 0; pass < 2; pass++) {
			Path file = directory.resolve("historic-" + pass + ".mpo");
			save(current, file);
			current = open(file);
			recalculate(current);
			Project reopened = current;
			onEdt(() -> {
				assertRecordedMonday(reopened);
				var recorded = assignment(reopened, TASK);
				assertEquals(0L, recorded.getResource().getEffectiveWorkCalendar().compare(MIDNIGHT + DAY, MIDNIGHT, false));
				assertEquals(0L, recorded.remainingWork(MIDNIGHT, MIDNIGHT + DAY));
				assertEquals(8 * HOUR, recorded.remainingWork(MIDNIGHT + DAY, MIDNIGHT + 2 * DAY));
				return null;
			});
		}
	}

	private static void assertRecordedMonday(Project project) {
		var recorded = assignment(project, TASK);
		org.junit.jupiter.api.Assertions.assertAll(
			() -> assertEquals(MONDAY, recorded.getActualStart(), "recorded actual start"),
			() -> assertEquals(MONDAY + 9 * HOUR, recorded.getStop(), "recorded stop at 17:00"),
			() -> assertEquals(8 * HOUR, actual(recorded, 0, 1), "recorded Monday work"),
			() -> assertEquals(0L, actual(recorded, 1, 1), "Tuesday's actual work was never entered"),
			() -> assertEquals(8 * HOUR, Duration.millis(recorded.getActualWork(null)), "actual total"),
			() -> assertEquals(32 * HOUR, Duration.millis(recorded.getRemainingWork()), "remaining total"),
			() -> assertEquals(0L, recorded.getActualFinish(), "partial work has no actual finish"),
			() -> assertEquals(0L, assignment(project, OTHER).getActualStart(), "unstarted assignment remains unstarted"),
			() -> assertEquals(0L, Duration.millis(assignment(project, OTHER).getActualWork(null)), "no invented actual work"));
	}

	@Test
	void clearedAndLaterActualWorkReopens(@TempDir Path directory) throws Exception {
		Project project = project(Rest.TASK_HOLIDAY, 2, 1);
		enter(project, 0, 1, 8);
		enter(project, 2, 1, 2);
		enter(project, 3, 1, 5);
		assertRoundTrip(project, 2, 1, directory);
		enter(project, 2, 1, 0);
		assertRoundTrip(project, 2, 1, directory);
		SwingUtilities.invokeAndWait(() -> assignment(project, TASK).setPercentComplete(0D));
		recalculate(project);
		assertRoundTrip(project, 2, 1, directory);
	}

	@Test
	void reopenedAssignmentKeepsBaselineAndAcceptsEditsAndUndo(@TempDir Path directory) throws Exception {
		Project project = project(Rest.TASK_HOLIDAY, 2, 1);
		enter(project, 0, 1, 8);
		((NormalTask) assignment(project, TASK).getTask()).saveCurrentToSnapshot(Integer.valueOf(0));
		var baseline = assignment(project, TASK).getBaselineValues(0);
		assertNotNull(baseline);
		Object before = assignment(project, TASK).backupDetail();
		List<WorkingCalendar> choices = baseCalendars();
		State planned = state(project);
		enter(project, 2, 1, 2);
		State recorded = state(project);
		var edit = new AssignmentDetailStateEdit(Map.of(assignment(project, TASK), before),
			Map.of(assignment(project, TASK), assignment(project, TASK).backupDetail()));
		SwingUtilities.invokeAndWait(edit::undo);
		recalculate(project);
		assertEquals(planned, state(project));
		assertEquals(choices, baseCalendars());
		assertRoundTrip(project, 2, 1, directory);
		// Reopening can register the project's named calendars independently of the edit.
		assertNamed(baseCalendars());
		choices = baseCalendars();
		SwingUtilities.invokeAndWait(edit::redo);
		recalculate(project);
		assertEquals(recorded, state(project));
		assertEquals(choices, baseCalendars());
		Project loaded = assertRoundTrip(project, 2, 1, directory);
		assertEquals(baseline, assignment(loaded, TASK).getBaselineValues(0));

		// The reopened day takes another entry as it did before saving.
		enter(project, 2, 1, 3);
		enter(loaded, 2, 1, 3);
		assertEquals(state(project), state(loaded));
		assertRoundTrip(loaded, 2, 1, directory);
		assertNamed(baseCalendars());
	}

	private static List<WorkingCalendar> baseCalendars() {
		return CalendarService.getInstance().getBaseCalendars();
	}

	private static void assertNamed(List<WorkingCalendar> calendars) {
		for (WorkingCalendar calendar : calendars)
			assertEquals(false, calendar.getName() == null || calendar.getName().isBlank(), "an unnamed base calendar is offered");
	}

	/** The XML of the same assignment goes through the same rows. */
	@Test
	void microsoftXmlKeepsTheRecordedDay(@TempDir Path directory) throws Exception {
		Project project = project(Rest.TASK_HOLIDAY, 2, 1);
		enter(project, 0, 1, 8);
		enter(project, 2, 1, 2);
		Path file = directory.resolve("actual.xml");
		try (var output = Files.newOutputStream(file)) {
			new MicrosoftImporter().saveProject(project, output);
		}
		var importer = new MicrosoftImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(file.toString());
		Project loaded;
		try (var input = Files.newInputStream(file)) {
			loaded = importer.loadProject(input);
		}
		opened.open(loaded);
		assertEquals(state(project), state(loaded));
	}

	@Test
	void failedSaveKeepsTheOriginalBytes(@TempDir Path directory) throws Exception {
		Project project = project(Rest.TASK_HOLIDAY, 2, 1);
		enter(project, 0, 1, 8);
		enter(project, 2, 1, 2);
		Path file = directory.resolve("original.mpo");
		save(project, file);
		byte[] original = Files.readAllBytes(file);
		Project loaded = open(file);
		assertArrayEquals(original, Files.readAllBytes(file), "opening does not write");
		// Profiles that contradict the totals make the export refuse the assignment.
		var profile = com.microproject.model.assignment.contour.PersonalContour.getInstance(List.of(
			com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(HOUR, 1D)));
		assignment(loaded, TASK).setImportedTimephasedWork(profile, profile);
		assertThrows(Exception.class, () -> save(loaded, file));
		assertArrayEquals(original, Files.readAllBytes(file));
	}

	private Project assertRoundTrip(Project project, int offset, int days, Path directory) throws Exception {
		State expected = state(project);
		Project loaded = project;
		for (int pass = 0; pass < 2; pass++) {
			Path file = Files.createTempFile(directory, "actual", ".mpo");
			save(loaded, file);
			loaded = open(file);
			assertEquals(expected, state(loaded), "pass " + pass);
			recalculate(loaded);
			assertEquals(expected, state(loaded), "recalculated, pass " + pass);
			// Only the assignment has the extra time; the plan calendars keep the day off.
			NormalTask task = (NormalTask) assignment(loaded, TASK).getTask();
			var planned = task.getWorkCalendar() != null ? task.getWorkCalendar()
				: assignment(loaded, TASK).getResource().getEffectiveWorkCalendar();
			long day = MIDNIGHT + offset * DAY;
			assertEquals(0L, planned.compare(day + days * DAY, day, false), "the day stays nonworking in the plan");
		}
		return loaded;
	}

	/** Edits on the EDT, as the usage view does, and lets the recalculation that the edit posts there finish. */
	private static void enter(Project project, int offset, int days, int hours) throws Exception {
		SwingUtilities.invokeAndWait(() -> enterOnEdt(project, offset, days, hours));
		recalculate(project);
	}

	private static void recalculate(Project project) throws Exception {
		SwingUtilities.invokeAndWait(project::recalculate);
	}

	/** Model work outside the EDT would race with the recalculations that edits post there. */
	private static <T> T onEdt(java.util.concurrent.Callable<T> work) throws Exception {
		var task = new java.util.concurrent.FutureTask<T>(work);
		SwingUtilities.invokeAndWait(task);
		SwingUtilities.invokeAndWait(() -> { });
		return task.get();
	}

	private static void enterOnEdt(Project project, int offset, int days, int hours) {
		var context = new FieldContext();
		context.setInterval(new ImmutableInterval(MIDNIGHT + offset * DAY, MIDNIGHT + (offset + days) * DAY));
		// Skips the dialog about an entry before the task start.
		boolean importing = com.microproject.util.Environment.isImporting();
		com.microproject.util.Environment.setImporting(true);
		try {
			assignment(project, TASK).setActualWork(hours * HOUR, context);
		} finally {
			com.microproject.util.Environment.setImporting(importing);
		}
	}

	private Project project(Rest rest, int offset, int days) throws Exception {
		return onEdt(() -> createProject(rest, offset, days));
	}

	private Project createProject(Rest rest, int offset, int days) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Holiday actuals", undo), undo);
		project.initialize(false, false);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		opened.open(project);
		var calendar = WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		calendar.setName("Days off");
		if (rest == Rest.WORK_WEEK) {
			var week = new WorkWeek();
			for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++)
				week.setWeekDay(day, day == 1 + offset ? WorkDay.getNonWorkingDay() : WorkDay.getDefaultWorkDay());
			calendar.addOrReplaceWorkWeekPeriod(new WorkWeekPeriod("Dated week", MIDNIGHT, MIDNIGHT + 4L * DAY, week));
		} else if (offset < 5) {
			for (int day = offset; day < offset + days; day++)
				calendar.addOrReplaceException(new WorkDay(MIDNIGHT + day * DAY));
		}
		if (rest == Rest.PROJECT_HOLIDAY) project.setWorkCalendar(calendar);
		for (String name : List.of(TASK, OTHER)) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
			task.getCurrentSchedule().setStart(MONDAY);
			var resource = project.getResourcePool().newResourceInstance();
			resource.setName(name + " worker");
			if (rest == Rest.TASK_HOLIDAY) task.setWorkCalendar(calendar);
			else resource.setWorkCalendar(calendar);
			var assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
			assignment.adjustRemainingDuration(40L * HOUR, false);
		}
		project.recalculate();
		return project;
	}

	private static long actual(Assignment assignment, int offset, int days) {
		var context = new FieldContext();
		context.setInterval(new ImmutableInterval(MIDNIGHT + offset * DAY, MIDNIGHT + (offset + days) * DAY));
		return Duration.millis(assignment.getActualWork(context));
	}

	private static Assignment assignment(Project project, String name) {
		return (Assignment) project.getTasks().stream().filter(task -> name.equals(task.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow().getRealAssignments().getFirst();
	}

	private record State(List<Long> values, List<Long> dailyWork, List<Long> dailyActual) {}

	private static State state(Project project) throws Exception {
		return onEdt(() -> readState(project));
	}

	private static State readState(Project project) {
		var values = new ArrayList<Long>();
		var work = new ArrayList<Long>();
		var actual = new ArrayList<Long>();
		for (String name : List.of(TASK, OTHER)) {
			Assignment assignment = assignment(project, name);
			values.addAll(List.of(assignment.getStart(), assignment.getEnd(), assignment.getStop(),
				assignment.getActualStart(), Duration.millis(assignment.getWork(null)),
				Duration.millis(assignment.getActualWork(null)), Duration.millis(assignment.getRemainingWork())));
			for (int day = 0; day < 16; day++) {
				var context = new FieldContext();
				context.setInterval(new ImmutableInterval(MIDNIGHT + day * DAY, MIDNIGHT + (day + 1) * DAY));
				work.add(Duration.millis(assignment.getWork(context)));
				actual.add(Duration.millis(assignment.getActualWork(context)));
			}
		}
		return new State(values, work, actual);
	}

	private static void save(Project project, Path path) throws Exception {
		onEdt(() -> {
			write(project, path);
			return null;
		});
	}

	private static void write(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive(), "save committed the requested file");
	}

	private Project open(Path path) throws Exception {
		return onEdt(() -> read(path));
	}

	private Project read(Path path) throws Exception {
		var importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(path.toString());
		importer.importFile();
		Project project = importer.getProject();
		opened.open(project);
		return project;
	}
}
