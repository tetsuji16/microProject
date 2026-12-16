/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.field.FieldContext;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.datatype.DurationDefaults;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class MpoProjectDatesRoundTripTest {
	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private static final Path SAMPLE = Path.of("..", "..", "samples", "CCPM sample English.mpo");
	private static final Instant EARLIEST_TASK_START = Instant.parse("2026-08-24T08:00:00Z");

	@TempDir
	Path temp;

	@Test
	void sharedResourceTaskCalendarKeepsHolidayAcrossSecondMpoSave() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Shared calendar", undo);
		Project source = Project.createProject(pool, undo);
		source.initialize(false, false);

		long hour = 3_600_000L;
		long friday = Instant.parse("2026-12-18T00:00:00Z").toEpochMilli();
		var base = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		base.setName("Ordinary parent");
		var shared = com.microproject.model.calendar.WorkingCalendar.getInstanceBasedOn(base);
		shared.setName("Shared shift");
		var closed = new com.microproject.model.calendar.WorkDay(friday, friday, "Friday holiday");
		closed.setWorkingHours(new com.microproject.model.calendar.WorkingHours());
		shared.addOrReplaceException(closed);

		source.setWorkCalendar(shared);
		var worker = pool.newResourceInstance();
		worker.setName("Calendar worker");
		worker.setWorkCalendar(shared);
		var activity = source.createScriptedTask();
		activity.setName("Calendar activity");
		activity.setTaskCalendar(shared);
		org.junit.jupiter.api.Assertions.assertSame(shared, activity.getTaskCalendar());
		org.junit.jupiter.api.Assertions.assertSame(shared, worker.getWorkCalendar());

		assertSharedHoliday(source, friday, hour, "before save");
		Path first = temp.resolve("calendar-cycle-1.mpo");
		Path second = temp.resolve("calendar-cycle-2.mpo");
		try (var out = Files.newOutputStream(first)) {
			assertTrue(new MpoFileImporter().saveProject(source, out));
		}
		Project firstOpen;
		try (var in = Files.newInputStream(first)) {
			firstOpen = new MpoFileImporter().loadProject(in);
		}
		assertSharedHoliday(firstOpen, friday, hour, "first reopen");
		try (var in = Files.newInputStream(first)) {
			assertSharedHoliday(new MpoFileImporter().loadProject(in), friday, hour, "independent first reopen");
		}
		try (var out = Files.newOutputStream(second)) {
			assertTrue(new MpoFileImporter().saveProject(firstOpen, out));
		}
		try (var in = Files.newInputStream(second)) {
			assertSharedHoliday(new MpoFileImporter().loadProject(in), friday, hour, "second reopen");
		}
	}

	private static void assertSharedHoliday(Project project, long day, long hour, String phase) {
		var worker = project.getResourcePool().getResourceList().stream()
			.filter(resource -> "Calendar worker".equals(resource.getName())).findFirst().orElseThrow();
		var activity = project.getTaskList().stream()
			.filter(task -> "Calendar activity".equals(task.getName())).findFirst().orElseThrow();
		assertEquals(0L, project.getWorkCalendar().compare(day + 17 * hour, day + 8 * hour, false), phase + " project");
		assertEquals(0L, activity.getWorkCalendar().compare(day + 17 * hour, day + 8 * hour, false), phase + " task");
		assertEquals(0L, worker.getWorkCalendar().compare(day + 17 * hour, day + 8 * hour, false), phase + " resource");
	}

	@Test
	void trackingPhysicalProgressIsEditableIndependentlyOfScheduledProgress() throws Exception {
		Project project = createDurationPinProject();
		Task task = project.findByUniqueId(101L);
		task.setPhysicalPercentComplete(0.20D);
		double scheduled = task.getPercentComplete();
		long start = task.getStart();
		long finish = task.getEnd();
		var field = com.microproject.configuration.Configuration.getFieldFromId("Field.physicalPercentComplete");
		var context = taskSheetContext();
		var model = project.getTaskModel();
		var node = model.search(task);
		assertTrue(field.isApplicable(task));
		assertFalse(field.isApplicable(project));
		assertFalse(field.isReadOnly(node, model, context));
		assertEquals(0.20D, field.getValue(node, model, context));
		var earlier = new MpoFileImporter();
		earlier.setProject(project);
		earlier.setFileName(temp.resolve("before-edit.mpo").toString());
		earlier.exportFile();
		assertTrue(earlier.confirmSavedState());

		model.setFieldValue(field, node, this, "50%", context, com.microproject.node.model.NodeModel.NORMAL);
		assertEquals(0.50D, task.getPhysicalPercentComplete());
		assertFalse(earlier.markSavedAfterConfirmation(project));
		assertTrue(project.needsSaving());
		project.getUndoController().undo();
		assertEquals(0.20D, task.getPhysicalPercentComplete());
		project.getUndoController().redo();
		assertEquals(0.50D, task.getPhysicalPercentComplete());
		org.junit.jupiter.api.Assertions.assertThrows(com.microproject.field.FieldParseException.class, () ->
			model.setFieldValue(field, node, this, "101%", context, com.microproject.node.model.NodeModel.NORMAL));
		assertEquals(0.50D, task.getPhysicalPercentComplete());
		Task reopened = saveAndReload(project).findByUniqueId(101L);
		assertEquals(0.50D, field.getValue(reopened, context));
		assertEquals(scheduled, reopened.getPercentComplete());
		assertEquals(start, reopened.getStart());
		assertEquals(finish, reopened.getEnd());
	}

	@Test
	void durationPinIsStoredPerSerializedTaskUidAndRestored() throws Exception {
		Project project = createDurationPinProject();
		NormalTask first = (NormalTask) project.findByUniqueId(101L);
		NormalTask second = (NormalTask) project.findByUniqueId(102L);
		FieldContext taskSheetContext = taskSheetContext();
		first.setDuration(2L * day(), taskSheetContext);
		assertTrue(first.isDurationPinnedByScheduleEdit());

		Path out = temp.resolve("duration-pin.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}
		try (ZipFile archive = new ZipFile(out.toFile())) {
			var mapper = new tools.jackson.databind.ObjectMapper();
			var json = mapper.readTree(
				archive.getInputStream(archive.getEntry("microproject/task-schedules.json")));
			var identities = mapper.readTree(
				archive.getInputStream(archive.getEntry("changes/task-identities.json")));
			var records = json.path("tasks");
			long firstSerializedUid = identities.path(Long.toString(first.getUniqueId())).longValue();
			long secondSerializedUid = identities.path(Long.toString(second.getUniqueId())).longValue();
			var firstRecord = findScheduleRecord(records, firstSerializedUid);
			var secondRecord = findScheduleRecord(records, secondSerializedUid);
			assertTrue(firstRecord.has("durationPinnedByScheduleEdit"));
			assertTrue(firstRecord.path("durationPinnedByScheduleEdit").asBoolean());
			assertFalse(secondRecord.has("durationPinnedByScheduleEdit"),
				"tasks without a pending duration rule omit the optional field");
		}
		Project reopened = load(out);
		NormalTask reopenedFirst = (NormalTask) reopened.findByUniqueId(101L);
		NormalTask reopenedSecond = (NormalTask) reopened.findByUniqueId(102L);
		assertTrue(durationPin(reopenedFirst));
		assertFalse(durationPin(reopenedSecond));
		assertEquals(Instant.parse("2026-06-08T08:00:00Z").toEpochMilli(), reopenedFirst.getStart());
		reopenedFirst.setEnd(Instant.parse("2026-06-15T17:00:00Z").toEpochMilli(), taskSheetContext);
		assertEquals(Instant.parse("2026-06-12T08:00:00Z").toEpochMilli(), reopenedFirst.getStart());
		assertEquals(2L * day(), com.microproject.datatype.Duration.millis(reopenedFirst.getDuration()));
		assertFalse(durationPin(reopenedFirst), "the first finish edit consumes the pin");

		Project afterFinish = saveAndReload(reopened);
		NormalTask secondFinishTask = (NormalTask) afterFinish.findByUniqueId(101L);
		assertFalse(durationPin(secondFinishTask));
		long preservedStart = secondFinishTask.getStart();
		secondFinishTask.setEnd(Instant.parse("2026-06-22T17:00:00Z").toEpochMilli(), taskSheetContext);
		assertEquals(preservedStart, secondFinishTask.getStart());
		assertTrue(com.microproject.datatype.Duration.millis(secondFinishTask.getDuration()) > 2L * day());
		NormalTask reopenedSuccessor = (NormalTask) afterFinish.findByUniqueId(102L);
		assertFalse(reopenedSuccessor.isManuallyScheduled());
		assertEquals(1, reopenedSuccessor.getPredecessorList().size());
	}

	@Test
	void ccpmSampleKeepsProjectDatesAcrossSaveAndReload() throws Exception {
		Project project = load(SAMPLE);
		Instant openedStart = Instant.ofEpochMilli(project.getStart());
		Instant openedEnd = Instant.ofEpochMilli(project.getEnd());
		Project reloaded = saveAndReload(project);
		assertAll(
			() -> assertEquals(openedStart, Instant.ofEpochMilli(project.getStart()), "source project start after save"),
			() -> assertEquals(openedEnd, Instant.ofEpochMilli(project.getEnd()), "source project end after save"),
			() -> assertEquals(openedStart, Instant.ofEpochMilli(reloaded.getStart()), "project start after save/reload"),
			() -> assertEquals(openedEnd, Instant.ofEpochMilli(reloaded.getEnd()), "project end after save/reload"));
	}

	@Test
	void ccpmSampleOpenStartIsHeaderStartOrEarlierTaskStart() throws Exception {
		// The header StartDate of this copy is one week after the earliest task start
		// (2026-08-24T08:00), so the opened project start moves earlier to that task start.
		Project project = load(sampleWithLaterHeaderStart());
		assertEquals(EARLIEST_TASK_START, Instant.ofEpochMilli(project.getStart()), "project start");
	}

	@Test
	void ccpmSampleKeepsProjectStartAfterRecalculationThenSaveAndReload() throws Exception {
		Project project = load(sampleWithLaterHeaderStart());
		Task first = (Task) project.getTaskOutlineIterator().next();
		// Reading late dates and recalculating is what an outline edit triggers: the scheduler then
		// schedules from the project start, which must still be the opened start.
		first.getLateStart();
		project.recalculate();
		Instant start = Instant.ofEpochMilli(project.getStart());
		Project reloaded = saveAndReload(project);
		assertAll(
			() -> assertEquals(EARLIEST_TASK_START, start, "start after recalculation"),
			() -> assertEquals(start, Instant.ofEpochMilli(reloaded.getStart()), "project start"));
		Task reloadedFirst = (Task) reloaded.getTaskOutlineIterator().next();
		reloadedFirst.getLateStart();
		reloaded.recalculate();
		assertAll(
			() -> assertEquals(start, Instant.ofEpochMilli(reloaded.getStart()), "start after recalculating reloaded"));
	}

	/**
	 * After recalculating, saving, and reloading, the project end should match
	 * the post-recalculation project end.
	 */
	@Test
	void ccpmSampleKeepsProjectEndAfterRecalculationThenSaveAndReload() throws Exception {
		Project project = load(SAMPLE);
		project.recalculate();
		Instant afterRecalcEnd = Instant.ofEpochMilli(project.getEnd());
		Project reloaded = saveAndReload(project);
		assertEquals(afterRecalcEnd, Instant.ofEpochMilli(reloaded.getEnd()), "project end after recalc+save/reload");
	}

	@Test
	void finishScheduledProjectEndSurvivesMpoSaveAndReload() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("finish scheduled round trip", undo), undo);
		project.initialize(false, false);
		project.setForward(false);
		long day = CalendarOption.getInstance().getMillisPerDay();
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		NormalTask second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setUniqueId(101L);
		second.setUniqueId(102L);
		first.setDuration(day);
		second.setDuration(2L * day);
		first.setForward(false);
		second.setForward(false);
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, this);
		project.recalculate();
		assertFalse(project.isForward(), "the source project must be scheduled from its finish date");
		assertFalse(first.getCurrentSchedule().isForward(), "the predecessor must use backward scheduling");
		long sourceEndBeforeSave = project.getEnd();
		long sourceFirstStart = first.getStart();
		long sourceFirstFinish = first.getEnd();
		long sourceSecondStart = second.getStart();
		long sourceSecondFinish = second.getEnd();
		Project reloaded = saveAndReload(project);
		Task reloadedFirst = reloaded.findByUniqueId(first.getUniqueId());
		Task reloadedSecond = reloaded.findByUniqueId(second.getUniqueId());
		assertAll(
			() -> assertFalse(reloaded.isForward(), "the reloaded project must remain finish-scheduled"),
			() -> assertEquals(sourceEndBeforeSave, project.getEnd(), "source project end after save"),
			() -> assertEquals(sourceEndBeforeSave, reloaded.getEnd(), "project end after reload"),
			() -> assertEquals(sourceFirstStart, reloadedFirst.getStart(), "first task start after reload"),
			() -> assertEquals(sourceFirstFinish, reloadedFirst.getEnd(), "first task finish after reload"),
			() -> assertEquals(sourceSecondStart, reloadedSecond.getStart(), "second task start after reload"),
			() -> assertEquals(sourceSecondFinish, reloadedSecond.getEnd(), "second task finish after reload"));
	}

	@Test
	void nonWorkingHeaderStartSurvivesRecalculationAndMpoRoundTrip() throws Exception {
		Path fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		String source = Files.readString(fixture, StandardCharsets.UTF_8)
			.replace("<StartDate>2026-10-12T08:00:00</StartDate>", "<StartDate>2026-10-11T18:00:00</StartDate>");
		Project project = new MspImporter().importProject(
			new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> { });
		Task task = project.getTaskOutlineIterator().next();
		long openedStart = project.getStart();
		long openedTaskStart = task.getStart();
		long openedTaskEnd = task.getEnd();
		assertEquals(Instant.parse("2026-10-11T18:00:00Z"), Instant.ofEpochMilli(openedStart), "header start as written");
		project.recalculate();
		assertAll(
			() -> assertEquals(openedStart, project.getStart(), "project start after recalculation"),
			() -> assertEquals(openedTaskStart, task.getStart(), "task start after recalculation"),
			() -> assertEquals(openedTaskEnd, task.getEnd(), "task end after recalculation"));
		Project reloaded = saveAndReload(project);
		Task reloadedTask = reloaded.getTaskOutlineIterator().next();
		assertAll(
			() -> assertEquals(openedStart, reloaded.getStart(), "project start after MPO reload"),
			() -> assertEquals(openedTaskStart, reloadedTask.getStart(), "task start after MPO reload"),
			() -> assertEquals(openedTaskEnd, reloadedTask.getEnd(), "task end after MPO reload"));
		reloaded.recalculate();
		assertAll(
			() -> assertEquals(openedStart, reloaded.getStart(), "project start after recalculating MPO reload"),
			() -> assertEquals(openedTaskStart, reloadedTask.getStart(), "task start after recalculating MPO reload"),
			() -> assertEquals(openedTaskEnd, reloadedTask.getEnd(), "task end after recalculating MPO reload"));
	}

	private Project saveAndReload(Project project) throws Exception {
		Path out = temp.resolve("roundtrip.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			new MpoFileImporter().saveProject(project, output);
		}
		return load(out);
	}

	private static boolean durationPin(Task task) throws Exception {
		return task.isDurationPinnedByScheduleEdit();
	}

	private static Project createDurationPinProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("MPO duration pin", undo), undo);
		project.initialize(false, false);
		long start = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
		long finish = Instant.parse("2026-06-08T17:00:00Z").toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		NormalTask second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setUniqueId(101L);
		second.setUniqueId(102L);
		first.setDuration(day());
		second.setDuration(day());
		first.setManualDates(start, finish);
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, project);
		project.recalculate();
		return project;
	}

	private static FieldContext taskSheetContext() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}

	private static long day() {
		return CalendarOption.getInstance().getMillisPerDay();
	}

	private static tools.jackson.databind.JsonNode findScheduleRecord(
		tools.jackson.databind.JsonNode records, long serializedUid) {
		for (tools.jackson.databind.JsonNode record : records) {
			if (record.path("taskUid").longValue() == serializedUid) return record;
		}
		throw new AssertionError("No task schedule record for serialized uid=" + serializedUid);
	}

	/**
	 * A copy of {@link #SAMPLE} whose MSPDI header StartDate is one week after the earliest task
	 * start, so opening it must move the project start earlier to that task.
	 */
	private Path sampleWithLaterHeaderStart() throws Exception {
		Path copy = temp.resolve("later-header-start.mpo");
		try (ZipFile source = new ZipFile(SAMPLE.toFile());
				java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(new FileOutputStream(copy.toFile()))) {
			String content = new String(source.getInputStream(source.getEntry("content.xml")).readAllBytes(), StandardCharsets.UTF_8);
			String header = "<StartDate>2026-08-24T08:00:00</StartDate>";
			assertTrue(content.contains(header), "sample header StartDate");
			byte[] moved = content.replaceFirst(header, "<StartDate>2026-08-31T08:00:00</StartDate>").getBytes(StandardCharsets.UTF_8);
			for (java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = source.entries(); entries.hasMoreElements();) {
				java.util.zip.ZipEntry entry = entries.nextElement();
				byte[] data = source.getInputStream(entry).readAllBytes();
				if (entry.getName().equals("content.xml")) {
					data = moved;
				} else if (entry.getName().equals("META-INF/manifest.xml")) {
					data = new String(data, StandardCharsets.UTF_8)
						.replaceFirst("projectSha256=\"[0-9a-f]+\"", "projectSha256=\"" + MpoFileImporter.sha256(moved) + "\"")
						.getBytes(StandardCharsets.UTF_8);
				}
				java.util.zip.ZipEntry copied = new java.util.zip.ZipEntry(entry.getName());
				if (entry.getMethod() == java.util.zip.ZipEntry.STORED) {
					copied.setMethod(java.util.zip.ZipEntry.STORED);
					copied.setSize(data.length);
					java.util.zip.CRC32 crc = new java.util.zip.CRC32();
					crc.update(data);
					copied.setCrc(crc.getValue());
				}
				out.putNextEntry(copied);
				out.write(data);
				out.closeEntry();
			}
		}
		return copy;
	}

	private Project load(Path file) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(file.toString());
		importer.importFile();
		return opened.open(importer.getProject());
	}

	@Test
	void nonStandardDurationDefaultsArePreservedAcrossMpoSaveAndReload() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("DurationDefaults test", undo), undo);
		project.initialize(false, false);

		// Set non-standard duration defaults (e.g., 7.5 hour day = 450 minutes)
		DurationDefaults customDefaults = new DurationDefaults(450.0, 2250.0, 20.0, com.microproject.datatype.TimeUnit.DAYS, com.microproject.datatype.TimeUnit.HOURS);
		project.setDurationDefaults(customDefaults);

		// Add a task to verify duration calculations use the custom defaults
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setUniqueId(1001L);
		task.setDuration((long) (2L * customDefaults.minutesPerDay() * 60_000L)); // 2 days in milliseconds

		Path out = temp.resolve("duration-defaults.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}

		// Verify the duration defaults entry exists in the MPO
		try (ZipFile archive = new ZipFile(out.toFile())) {
			var entry = archive.getEntry("microproject/duration-defaults.json");
			assertTrue(entry != null, "duration-defaults.json entry should exist in MPO");
		}

		// Reload and verify duration defaults are preserved
		Project reloaded = load(out);
		DurationDefaults reloadedDefaults = reloaded.getDurationDefaults();
		assertEquals(customDefaults.minutesPerDay(), reloadedDefaults.minutesPerDay(), 0.001, "minutesPerDay should be preserved");
		assertEquals(customDefaults.minutesPerWeek(), reloadedDefaults.minutesPerWeek(), 0.001, "minutesPerWeek should be preserved");
		assertEquals(customDefaults.daysPerMonth(), reloadedDefaults.daysPerMonth(), 0.001, "daysPerMonth should be preserved");
		assertEquals(customDefaults.durationEnteredIn(), reloadedDefaults.durationEnteredIn(), "durationEnteredIn should be preserved");
		assertEquals(customDefaults.workUnit(), reloadedDefaults.workUnit(), "workUnit should be preserved");

		// Verify duration calculation uses the custom defaults
		NormalTask reloadedTask = (NormalTask) reloaded.findByUniqueId(task.getUniqueId());
		assertEquals((long) (2L * customDefaults.minutesPerDay() * 60_000L), com.microproject.datatype.Duration.millis(reloadedTask.getDuration()), "Task duration should use custom defaults");
	}

	@Test
	void oldMpoWithoutDurationDefaultsLoadsWithProductDefaults() throws Exception {
		// Create a project with product defaults (no custom duration defaults)
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Product defaults test", undo), undo);
		project.initialize(false, false);

		Path out = temp.resolve("product-defaults.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}

		// Manually remove the duration-defaults.json entry AND its manifest checksum to simulate an old MPO
		Path modified = temp.resolve("product-defaults-modified.mpo");
		try (ZipFile archive = new ZipFile(out.toFile())) {
			var entries = new java.util.LinkedHashMap<String, byte[]>();
			java.util.Enumeration<?> e = archive.entries();
			while (e.hasMoreElements()) {
				java.util.zip.ZipEntry ze = (java.util.zip.ZipEntry) e.nextElement();
				String name = ze.getName();
				if (!"microproject/duration-defaults.json".equals(name)) {
					try (var is = archive.getInputStream(ze)) {
						entries.put(name, is.readAllBytes());
					}
				}
			}
			// Also remove the manifest checksum for the removed entry
			if (entries.containsKey("META-INF/manifest.xml")) {
				String manifest = new String(entries.get("META-INF/manifest.xml"), java.nio.charset.StandardCharsets.UTF_8);
				// Remove the checksum line for duration-defaults.json
				manifest = manifest.replaceAll("(?m)^.*duration-defaults\\.json.*\\n", "");
				entries.put("META-INF/manifest.xml", manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			}
			try (var fos = new FileOutputStream(modified.toFile());
				 var zos = new java.util.zip.ZipOutputStream(fos)) {
				for (var entry : entries.entrySet()) {
					zos.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));
					zos.write(entry.getValue());
					zos.closeEntry();
				}
			}
		}

		// Reload should work and use product defaults
		Project reloaded = load(modified);
		DurationDefaults reloadedDefaults = reloaded.getDurationDefaults();
		assertEquals(DurationDefaults.PRODUCT_DEFAULTS.minutesPerDay(), reloadedDefaults.minutesPerDay(), 0.001);
		assertEquals(DurationDefaults.PRODUCT_DEFAULTS.minutesPerWeek(), reloadedDefaults.minutesPerWeek(), 0.001);
	}

	// Keep the first task at the project origin so a moved start cannot mask
	// a finish error. An optional 1h FS anchor keeps even SS -1h on Monday.
	@ParameterizedTest
	@CsvSource({"1,-1", "1,0", "1,1", "0,0", "0,1"})
	void startLinkedFinishSurvivesRestoreAndLateRead(int anchorHours, int lagHours) throws Exception {
		long hour = 3_600_000L;
		long monday = Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("SS", undo), undo);
		project.initialize(false, false);
		project.setStartDate(monday);
		NormalTask anchor = anchorHours == 0 ? null : project.createScriptedTask();
		NormalTask source = project.createScriptedTask();
		NormalTask target = project.createScriptedTask();
		source.setUniqueId(102L);
		source.setName("A");
		source.setDuration((3 - anchorHours) * hour);
		target.setUniqueId(103L);
		target.setName("B");
		target.setDuration(hour);
		var service = DependencyService.getInstance();
		if (anchor != null) {
			anchor.setUniqueId(101L);
			anchor.setName("C");
			anchor.setDuration(hour);
			service.newDependency(anchor, source, DependencyType.Kind.FS, 0L, project);
		}
		service.newDependency(source, target, DependencyType.Kind.SS, lagHours * hour, project);
		project.recalculate();
		Path file = temp.resolve("ss.mpo");
		for (int cycle = 0; cycle < 2; cycle++) {
			assertStartLinkedSchedule(project, monday, hour, anchorHours, lagHours);
			var writer = new MpoFileImporter();
			writer.setFileName(file.toString());
			writer.setProject(project);
			writer.exportFile();
			assertTrue(writer.markSavedAfterConfirmation(project));
			byte[] xml;
			try (var zip = new ZipFile(file.toFile())) {
				xml = zip.getInputStream(zip.getEntry(MpoFileImporter.PROJECT_ENTRY)).readAllBytes();
			}
			var root = MspdiProjectBoundary.parseSecureDocument(xml).getDocumentElement();
			assertEquals("2026-12-14T11:00:00", MspdiProjectBoundary.childText(root, "FinishDate", root.getNamespaceURI()));
			project = load(file);
			assertStartLinkedSchedule(project, monday, hour, anchorHours, lagHours);
			project.recalculate();
			assertStartLinkedSchedule(project, monday, hour, anchorHours, lagHours);
			Project external = new MspImporter().importProject(new ByteArrayInputStream(xml), "xml", (p, label) -> { });
			assertStartLinkedSchedule(external, monday, hour, anchorHours, lagHours);
			external.recalculate();
			assertStartLinkedSchedule(external, monday, hour, anchorHours, lagHours);
		}
	}

	private static void assertStartLinkedSchedule(Project project, long monday, long hour, int anchorHours, int lagHours) {
		Task source = project.findByUniqueId(102L);
		Task target = project.findByUniqueId(103L);
		long finish = monday + 3 * hour;
		long expectedSlack = (2 - anchorHours - lagHours) * hour;
		assertEquals(monday, project.getStart());
		assertEquals(finish, project.getEnd());
		assertEquals(monday + anchorHours * hour, source.getStart());
		assertEquals(finish, source.getEnd());
		assertEquals(monday + (anchorHours + lagHours) * hour, target.getStart());
		assertEquals(monday + (anchorHours + lagHours + 1) * hour, target.getEnd());
		assertEquals(finish, source.getLateFinish());
		assertEquals(source.getStart(), source.getLateStart());
		assertEquals(0L, source.getTotalSlack());
		assertTrue(source.isCritical());
		assertEquals(finish, target.getLateFinish());
		assertEquals(expectedSlack, target.getTotalSlack());
		assertEquals(expectedSlack, target.getFreeSlack());
		assertEquals(expectedSlack == 0, target.isCritical());
		if (anchorHours != 0) {
			var anchor = project.findByUniqueId(101L);
			assertEquals(monday, anchor.getStart());
			assertEquals(monday + hour, anchor.getEnd());
			assertEquals(0L, anchor.getTotalSlack());
		}
		assertEquals(finish, project.getEnd());
	}
}
