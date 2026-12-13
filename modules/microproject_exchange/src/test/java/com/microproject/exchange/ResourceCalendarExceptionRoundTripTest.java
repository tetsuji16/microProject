/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.CalendarRecurrence;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.RecurringCalendarException;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.persistence.FileImporter;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

/** #2386: inspect the exported resource's calendar, not an unused ancestor left in the file. */
class ResourceCalendarExceptionRoundTripTest {
	private static final long HOUR = 3_600_000L;
	private static final long DAY = 24 * HOUR;
	private static final long MONDAY = Instant.parse("2030-06-03T00:00:00Z").toEpochMilli();

	private enum Rule {
		HOLIDAY(1), CHILD_WORKS(0), CHILD_OFF(1), WEEKLY(1), RANGE(0), RECURRING(1), PLAIN(0);
		final int daysOff;
		Rule(int daysOff) { this.daysOff = daysOff; }
	}

	// Ordinary import registers calendars. Keep that state out of other test classes.
	@ParameterizedTest
	@ValueSource(strings = {"mpo", "xml"})
	void twoExportsResolveTheSameWorkingTime(String format, @TempDir Path dir) throws Exception {
		Path log = dir.resolve("worker.log");
		var child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-Duser.language=" + java.util.Locale.getDefault().getLanguage(),
			"-Duser.country=" + java.util.Locale.getDefault().getCountry(), "-Duser.timezone=" + java.util.TimeZone.getDefault().getID(),
			"-Djava.util.prefs.userRoot=" + dir.resolve("prefs"), "-cp", System.getProperty("java.class.path"),
			getClass().getName(), format, dir.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(child.waitFor(120, TimeUnit.SECONDS), "Calendar worker timed out");
			assertEquals(0, child.exitValue(), Files.readString(log));
		} finally {
			if (child.isAlive()) child.destroyForcibly();
		}
	}

	public static void main(String[] args) {
		try {
			for (var rule : Rule.values()) roundTrip(rule, args[0], Path.of(args[1]));
			System.exit(0);
		} catch (Throwable failure) {
			failure.printStackTrace();
			System.exit(1);
		}
	}

	private static void roundTrip(Rule rule, String format, Path dir) throws Exception {
		var project = fixture(rule);
		Path first = dir.resolve(rule + "-1." + format);
		byte[] original = null;
		FileTime modified = null;
		try {
			verify(project, rule);
			for (int pass = 1; pass <= 2; pass++) {
				Path file = dir.resolve(rule + "-" + pass + "." + format);
				var service = CalendarService.getInstance();
				var defaults = service.getDefaultInstance().makeScratchCopy();
				var standard = service.getStandardInstance().makeScratchCopy();
				var bases = service.getBaseCalendars();
				var derived = service.getDerivedCalendars();
				var active = calendar(project);
				var before = active.makeScratchCopy();
				var parent = (WorkingCalendar) active.getBaseCalendar();
				var previous = parent == null ? null : parent.makeScratchCopy();
				var writer = handler(format);
				writer.setProject(project);
				writer.setFileName(file.toString());
				writer.exportFile();
				if (writer instanceof MpoFileImporter mpo) assertTrue(mpo.markSavedAfterConfirmation(project));
				assertSame(active, calendar(project));
				assertTrue(active.hasSameDefinition(before));
				if (parent != null) assertTrue(parent.hasSameDefinition(previous));
				assertTrue(service.getStandardInstance().hasSameDefinition(standard));
				assertTrue(service.getDefaultInstance().hasSameDefinition(defaults));
				assertEquals(bases, service.getBaseCalendars());
				assertEquals(derived, service.getDerivedCalendars());
				project.dispose();
				project = null;
				if (pass == 1) {
					original = Files.readAllBytes(first);
					modified = Files.getLastModifiedTime(first);
				}
				verifyWire(file, rule);
				var reader = handler(format);
				reader.setProjectFactory(ProjectFactory.getInstance());
				reader.setFileName(file.toString());
				reader.importFile();
				project = reader.getProject();
				Project.activateCalendarOption(project);
				project.recalculate();
				verify(project, rule);
				assertArrayEquals(original, Files.readAllBytes(first));
				assertEquals(modified, Files.getLastModifiedTime(first));
			}
		} finally {
			if (project != null) project.dispose();
		}
	}

	private static FileImporter handler(String format) {
		return "mpo".equals(format) ? new MpoFileImporter() : new MicrosoftImporter();
	}

	private static Project fixture(Rule rule) throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("calendar", undo), undo);
		project.initialize(false, false);
		Project.activateCalendarOption(project);
		project.setName("Calendar test");
		project.setStart(MONDAY + 8 * HOUR);
		project.setStartConstraint(MONDAY + 8 * HOUR);
		var standard = CalendarService.getInstance().getStandardInstance();
		project.setWorkCalendar(standard.copyForBaselineSnapshot());
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Service");
		task.setUniqueId(91L);
		task.setDuration(4 * HOUR);
		task.setScheduleConstraint(ConstraintType.Kind.SNET, MONDAY + 8 * HOUR);
		task.getCurrentSchedule().setStart(MONDAY + 8 * HOUR);
		task.setWorkCalendar(project.getWorkCalendar());
		task.setIgnoreResourceCalendar(false);

		var resource = project.getResourcePool().createScriptedResource();
		resource.setName("Technician");
		var base = standard.copyForBaselineSnapshot();
		base.setName("Site " + rule);
		if (rule != Rule.PLAIN && rule != Rule.WEEKLY) {
			// Check the full inherited range separately from the assignment intersection on June 3.
			var exception = rule == Rule.RANGE
				? new WorkDay(MONDAY + 8 * DAY, MONDAY + 9 * DAY, "Site exception")
				: new WorkDay(MONDAY, MONDAY, "Site exception");
			if (rule == Rule.CHILD_OFF) exception.setWorkingHours(standard.getDerivedWeekDay(1).getWorkingHours());
			base.addOrReplaceException(exception);
		}
		// MPXJ itself creates a derived resource calendar on the first read of HOLIDAY.
		var selected = base;
		if (rule != Rule.HOLIDAY) {
			selected = WorkingCalendar.getInstanceBasedOn(base);
			selected.setName("Personal " + rule);
			if (rule == Rule.CHILD_WORKS || rule == Rule.CHILD_OFF) {
				var exception = new WorkDay(MONDAY, MONDAY, "Personal exception");
				if (rule == Rule.CHILD_WORKS) exception.setWorkingHours(standard.getDerivedWeekDay(1).getWorkingHours());
				selected.addOrReplaceException(exception);
			}
			if (rule == Rule.WEEKLY) selected.setWeekDay(1, new WorkDay());
			if (rule == Rule.RECURRING) {
				selected.setWeekDay(5, new WorkDay());
				long first = Instant.parse("2031-01-01T00:00:00Z").toEpochMilli();
				var recurrence = CalendarRecurrence.yearly(first, 1, false, 1, 1, 1, 1,
					CalendarRecurrence.EndMode.AFTER_OCCURRENCES, 0, 3);
				selected.addOrReplaceRecurringException(new RecurringCalendarException(
					new WorkDay(first, first, "Annual shutdown"), recurrence));
			}
		}
		resource.setWorkCalendar(selected);
		assertNotNull(AssignmentService.getInstance().newAssignment(task, resource, 1d, 0L,
			ResourceCalendarExceptionRoundTripTest.class));
		task.setManuallyScheduled(false);
		task.setDuration(4 * HOUR);
		project.recalculate();
		return project;
	}

	private static WorkingCalendar calendar(Project project) {
		var resource = ResourcePool.findResourceByName("Technician", project.getResourcePool());
		assertNotNull(resource);
		assertEquals(1, resource.getAssignments().size());
		assertNotNull(((NormalTask) project.findByUniqueId(91L)).findAssignment(resource));
		return (WorkingCalendar) resource.getWorkCalendar();
	}

	private static void verify(Project project, Rule rule) {
		var task = (NormalTask) project.findByUniqueId(91L);
		assertFalse(task.isIgnoreResourceCalendar());
		var active = calendar(project);
		for (int day : new int[] {0, 1, 2, 4, 7, 8, 9, 10}) {
			long morning = MONDAY + day * DAY + 8 * HOUR;
			boolean closed = day < rule.daysOff || rule == Rule.WEEKLY && day == 7
				|| rule == Rule.RECURRING && day == 4 || rule == Rule.RANGE && (day == 8 || day == 9);
			assertEquals(closed ? 0 : 3 * HOUR, active.compare(morning + 3 * HOUR, morning, false), rule + " day " + day);
		}
		assertEquals(Instant.ofEpochMilli(MONDAY + rule.daysOff * DAY + 13 * HOUR), Instant.ofEpochMilli(task.getEnd()), rule.name());
		assertEquals(rule == Rule.RECURRING ? 1 : 0, active.getEffectiveRecurringExceptions().size());
		if (rule == Rule.RECURRING) assertEquals(3,
			active.getEffectiveRecurringExceptions().getFirst().getRecurrence().occurrenceDates().size());
	}

	private static byte[] content(Path file) throws Exception {
		if (file.toString().endsWith(".xml")) return Files.readAllBytes(file);
		try (var input = new ZipFile(file.toFile())) {
			return input.getInputStream(input.getEntry(MpoFileImporter.PROJECT_ENTRY)).readAllBytes();
		}
	}

	private static String field(Element row, String name) {
		return MspdiProjectBoundary.childText(row, name, row.getNamespaceURI());
	}

	private static void verifyWire(Path file, Rule rule) throws Exception {
		var document = MspdiProjectBoundary.parseSecureDocument(content(file));
		var calendars = new HashMap<String, Element>();
		var rows = document.getElementsByTagNameNS("*", "Calendar");
		for (int i = 0; i < rows.getLength(); i++) {
			var row = (Element) rows.item(i);
			assertNull(calendars.put(field(row, "UID"), row));
		}
		var resources = document.getElementsByTagNameNS("*", "Resource");
		String id = null;
		for (int i = 0; i < resources.getLength(); i++) {
			var row = (Element) resources.item(i);
			if ("Technician".equals(field(row, "Name"))) id = field(row, "CalendarUID");
		}
		assertNotNull(id);
		var seen = new HashSet<String>();
		while (id != null && !id.equals("-1")) {
			assertTrue(seen.add(id), "Calendar loop");
			var row = calendars.get(id);
			assertNotNull(row, "Missing calendar " + id);
			var exceptions = row.getElementsByTagNameNS("*", "Exception");
			if (exceptions.getLength() != 0) {
				assertFalse(rule == Rule.PLAIN || rule == Rule.WEEKLY, "Spurious dated exception");
				assertEquals(rule == Rule.RECURRING ? 2 : 1, exceptions.getLength(), "Explicit dates plus intact rules only");
				var date = (Element) exceptions.item(0);
				if ("Annual shutdown".equals(field(date, "Name"))) date = (Element) exceptions.item(1);
				assertEquals(rule == Rule.CHILD_WORKS || rule == Rule.CHILD_OFF ? "Personal exception" : "Site exception",
					field(date, "Name"), file.toString());
				assertEquals(rule == Rule.CHILD_WORKS ? "1" : "0", field(date, "DayWorking"));
				var period = (Element) date.getElementsByTagNameNS("*", "TimePeriod").item(0);
				assertTrue(field(period, "FromDate").startsWith(rule == Rule.RANGE ? "2030-06-11" : "2030-06-03"));
				assertTrue(field(period, "ToDate").startsWith(rule == Rule.RANGE ? "2030-06-12" : "2030-06-03"));
				return;
			}
			id = field(row, "BaseCalendarUID");
		}
		assertTrue(rule == Rule.PLAIN || rule == Rule.WEEKLY, file + " missing effective holiday: " + seen);
	}
}
