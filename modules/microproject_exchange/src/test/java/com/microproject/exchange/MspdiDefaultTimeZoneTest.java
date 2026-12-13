/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;

import com.microproject.configuration.FieldDictionary;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.mpx.converter.MpxAssignmentConverter;
import com.microproject.exchange.mpx.converter.MpxImportState;
import com.microproject.exchange.serialize.MPXConverter;
import com.microproject.field.CustomFields;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/**
 * MSPDI default times (#989), assignment baseline dates (#2106) and custom dates (#2384) are floating values.
 * Each zone runs in its own JVM: MPXJ caches per-thread calendars, so the
 * default zone cannot be switched reliably inside one process.
 */
class MspdiDefaultTimeZoneTest {
	@ParameterizedTest
	@ValueSource(strings = {"UTC", "Asia/Tokyo", "America/Los_Angeles", "Asia/Kolkata"})
	void defaultTimesSurviveRoundTripInEveryHostZone(String zone, @TempDir Path tempDir) throws Exception {
		Path log = tempDir.resolve("worker.log");
		boolean japanese = zone.equals("Asia/Tokyo");
		Process worker = new ProcessBuilder(List.of(
				Path.of(System.getProperty("java.home"), "bin", "java").toString(),
				"-Duser.timezone=" + zone, "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8",
				"-Duser.language=" + (japanese ? "ja" : "en"), "-Duser.country=" + (japanese ? "JP" : "US"),
				"-cp", System.getProperty("java.class.path"), MspdiDefaultTimeZoneTest.class.getName(), tempDir.toString()))
			.redirectErrorStream(true).redirectOutput(log.toFile()).start();
		assertTrue(worker.waitFor(120, TimeUnit.SECONDS), "worker timed out in " + zone);
		assertEquals(0, worker.exitValue(), () -> zone + ": " + readLog(log));
	}

	/** Child JVM entry point; a non-zero exit fails the parameterized case. */
	public static void main(String[] args) {
		try {
			verifyInCurrentZone();
			verifyAssignmentBaselinesInCurrentZone();
			verifyCustomDates(Path.of(args[0], "date-only.mpo"), true);
			verifyCustomDates(Path.of(args[0], "date-time.mpo"), false);
			System.exit(0);
		} catch (Throwable failure) {
			failure.printStackTrace();
			System.exit(1);
		}
	}

	private static void verifyInCurrentZone() throws Exception {
		// 08:00 on the 2026 US fall-back day prints as 07:00 in Los Angeles if that date's offset is applied.
		GregorianCalendar transitionDay = DateTime.calendarInstance(2026, Calendar.NOVEMBER, 1);
		transitionDay.set(Calendar.HOUR_OF_DAY, 8);
		Calendar local = Calendar.getInstance();
		local.setTime(MPXConverter.toMpxTimeOfDay(transitionDay));
		assertEquals(8, local.get(Calendar.HOUR_OF_DAY), "time of day on a DST transition date");

		Path fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		Project project;
		// Microsoft defines these optional Project children as the defaults for new tasks:
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/project-element?view=project-client-2016
		String source = Files.readString(fixture, StandardCharsets.UTF_8)
			.replace("<DefaultStartTime>08:00:00</DefaultStartTime>", "<DefaultStartTime>09:00:00</DefaultStartTime>")
			.replace("<DefaultFinishTime>17:00:00</DefaultFinishTime>", "<DefaultFinishTime>18:00:00</DefaultFinishTime>");
		try (InputStream input = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8))) {
			project = new MspImporter().importProject(input, "xml", (progress, label) -> { });
		}
		String exported = mspdi(project);
		assertDefaultTimes(exported, "MSPDI export");
		Project xmlReloaded = new MspImporter().importProject(
			new ByteArrayInputStream(exported.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> { });
		assertDefaultTimes(mspdi(xmlReloaded), "MSPDI export after XML reopen");
		byte[] mpo = mpo(project);
		assertDefaultTimes(contentXml(mpo), "MPO content.xml");

		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo));
		assertDefaultTimes(contentXml(mpo(reopened)), "MPO content.xml after reopen");
		assertDefaultTimes(mspdi(reopened), "MSPDI export after reopen");
		assertEquals(9, reopened.getCalendarOption().getDefaultStartTime().get(Calendar.HOUR_OF_DAY));
		assertEquals(18, reopened.getCalendarOption().getDefaultEndTime().get(Calendar.HOUR_OF_DAY));
		com.microproject.options.CalendarOption edited = reopened.getCalendarOption().copy();
		edited.getDefaultStartTime().set(Calendar.HOUR_OF_DAY, 10);
		reopened.setCalendarOption(edited);
		assertTrue(mspdi(reopened).contains("<DefaultStartTime>10:00:00</DefaultStartTime>"));
		assertDefaultTimes(mspdi(project), "original project after editing reopened project");
	}

	private record ScalarBaseline(LocalDateTime start, LocalDateTime finish, java.time.Duration work) {
		private static ScalarBaseline parse(String start, String finish, String work) {
			return new ScalarBaseline(start == null ? null : LocalDateTime.parse(start),
				finish == null ? null : LocalDateTime.parse(finish),
				work == null ? null : java.time.Duration.parse(work));
		}

		private Assignment.BaselineValues toModel() {
			return new Assignment.BaselineValues(epochMilli(start), epochMilli(finish),
				work == null ? null : Long.valueOf(work.toMillis()));
		}
	}

	private static Long epochMilli(LocalDateTime time) {
		return time == null ? null : Long.valueOf(time.toInstant(ZoneOffset.UTC).toEpochMilli());
	}

	private static void verifyAssignmentBaselinesInCurrentZone() throws Exception {
		Path fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		String source = Files.readString(fixture, StandardCharsets.UTF_8)
			.replace("2026-10-05T17:00:00", "2026-03-08T02:30:00")
			.replace("2026-10-07T17:00:00", "2026-11-01T08:00:00")
			.replace("2026-10-08T17:00:00", "2026-11-01T17:00:00")
			// A second assignment with the same baseline slot detects a mix-up between UIDs.
			.replace("</Resources>", """
				<Resource><UID>2</UID><ID>2</ID><Name>Control resource</Name><MaxUnits>1</MaxUnits></Resource>
				</Resources>""")
			.replace("</Assignments>", """
				<Assignment>
				    <UID>2</UID><TaskUID>1</TaskUID><ResourceUID>2</ResourceUID>
				    <Start>2026-10-12T08:00:00</Start><Finish>2026-10-12T17:00:00</Finish>
				    <Work>PT8H0M0S</Work><Units>1</Units>
				    <Baseline><Number>0</Number><Start>2026-10-01T08:00:00</Start><Finish>2026-10-01T17:00:00</Finish><Work>PT8H0M0S</Work></Baseline>
				</Assignment>
				</Assignments>""");
		Map<Integer, ScalarBaseline> dstSlots = Map.of(
			0, ScalarBaseline.parse("2026-03-08T02:30:00", null, "PT8H"),
			9, ScalarBaseline.parse(null, null, "PT0S"),
			10, ScalarBaseline.parse("2026-11-01T08:00:00", "2026-11-01T17:00:00", "PT4H"));
		Map<Integer, ScalarBaseline> controlSlots = Map.of(
			0, ScalarBaseline.parse("2026-10-01T08:00:00", "2026-10-01T17:00:00", "PT8H"));
		Map<Long, Map<Integer, ScalarBaseline>> expected = Map.of(1L, dstSlots, 2L, controlSlots);
		assertAssignmentBaselineXml(source, expected, "fixture");

		Project imported = importMspdi(source);
		assertAssignmentBaselineModel(imported, expected, "MSPDI import");
		String exported = mspdi(imported);
		assertAssignmentBaselineXml(exported, expected, "MSPDI export");
		assertAssignmentBaselineModel(importMspdi(exported), expected, "MSPDI reopen");

		byte[] archived = mpo(imported);
		assertAssignmentBaselineXml(contentXml(archived), expected, "MPO initial content.xml");
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(archived));
		assertAssignmentBaselineModel(reopened, expected, "MPO reopen");
		assertAssignmentBaselineXml(mspdi(reopened), expected, "MSPDI export after MPO reopen");
		byte[] resaved = mpo(reopened);
		assertAssignmentBaselineXml(contentXml(resaved), expected, "MPO resaved content.xml");
		assertAssignmentBaselineModel(new MpoFileImporter().loadProject(new ByteArrayInputStream(resaved)),
			expected, "MPO second reopen");

		// Binary MPP and other MPXJ inputs do not have raw MSPDI scalar overrides.
		org.mpxj.ProjectFile modelSource = new org.mpxj.ProjectFile();
		org.mpxj.ResourceAssignment sourceAssignment = modelSource.addTask()
			.addResourceAssignment(modelSource.addResource());
		sourceAssignment.setBaselineStart(7, LocalDateTime.parse("2026-03-08T02:30:00"));
		sourceAssignment.setBaselineFinish(7, LocalDateTime.parse("2026-03-08T04:30:00"));
		new MpxAssignmentConverter().importBaselines(sourceAssignment, baselineAssignments(reopened).get(1L),
			new MpxImportState());
		Map<Integer, ScalarBaseline> fallbackSlots = new HashMap<>(dstSlots);
		fallbackSlots.put(7, ScalarBaseline.parse("2026-03-08T02:30:00", "2026-03-08T04:30:00", null));
		assertAssignmentBaselineModel(reopened, Map.of(1L, fallbackSlots, 2L, controlSlots),
			"MPXJ fallback import without raw MSPDI");
	}

	private static Project importMspdi(String xml) throws Exception {
		return new MspImporter().importProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
			"xml", (progress, label) -> { });
	}

	private static Map<Long, Assignment> baselineAssignments(Project project) {
		var task = project.getTaskList().stream()
			.filter(candidate -> "Assignment baseline task".equals(candidate.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
		Map<Long, Assignment> assignments = new HashMap<>();
		for (Object item : task.getAssignments()) {
			Assignment assignment = (Assignment) item;
			assertTrue(!assignments.containsKey(assignment.getUniqueId()), "duplicate assignment UID");
			assignments.put(assignment.getUniqueId(), assignment);
		}
		return assignments;
	}

	private static void assertAssignmentBaselineModel(Project project,
		Map<Long, Map<Integer, ScalarBaseline>> expected, String route) {
		Map<Long, Assignment> assignments = baselineAssignments(project);
		assertEquals(expected.keySet(), assignments.keySet(), route + " assignment UIDs");
		expected.forEach((uid, values) -> {
			Map<Integer, Assignment.BaselineValues> actual = new HashMap<>();
			for (int slot = 0; slot <= 10; slot++) {
				Assignment.BaselineValues value = assignments.get(uid).getBaselineValues(slot);
				if (value != null) actual.put(slot, value);
			}
			Map<Integer, Assignment.BaselineValues> expectedModel = new HashMap<>();
			values.forEach((slot, value) -> expectedModel.put(slot, value.toModel()));
			assertEquals(expectedModel, actual, route + " assignment " + uid);
		});
	}

	private static void assertAssignmentBaselineXml(String xml,
		Map<Long, Map<Integer, ScalarBaseline>> expected, String route) throws Exception {
		Element root = MspdiProjectBoundary.parseSecureDocument(xml.getBytes(StandardCharsets.UTF_8))
			.getDocumentElement();
		String ns = root.getNamespaceURI();
		var assignmentNodes = root.getElementsByTagNameNS(ns, "Assignment");
		Map<Long, Map<Integer, ScalarBaseline>> actual = new HashMap<>();
		for (int i = 0; i < assignmentNodes.getLength(); i++) {
			Element assignment = (Element) assignmentNodes.item(i);
			long uid = Long.parseLong(MspdiProjectBoundary.childText(assignment, "UID", ns));
			assertTrue(!actual.containsKey(uid), route + " duplicate assignment UID " + uid);
			Map<Integer, ScalarBaseline> slots = new HashMap<>();
			var baselines = assignment.getElementsByTagNameNS(ns, "Baseline");
			for (int j = 0; j < baselines.getLength(); j++) {
				Element baseline = (Element) baselines.item(j);
				int slot = Integer.parseInt(MspdiProjectBoundary.childText(baseline, "Number", ns));
				assertTrue(!slots.containsKey(slot), route + " duplicate slot " + slot);
				slots.put(slot, ScalarBaseline.parse(MspdiProjectBoundary.childText(baseline, "Start", ns),
					MspdiProjectBoundary.childText(baseline, "Finish", ns),
					MspdiProjectBoundary.childText(baseline, "Work", ns)));
			}
			actual.put(uid, slots);
		}
		assertEquals(expected, actual, route);
	}

	private static void verifyCustomDates(Path file, boolean dateOnly) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("local", undo), undo);
		project.initialize(false, false);
		Project.activateCalendarOption(project);
		project.setName("Custom dates");
		long start = epochMilli(LocalDateTime.parse("2030-06-03T08:00:00"));
		project.setStart(start);
		project.setStartConstraint(start);
		project.setWorkCalendar(CalendarService.getInstance().getStandardInstance().copyForBaselineSnapshot());
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setUniqueId(91);
		task.setName("Task");
		task.setDuration(TimeUnit.HOURS.toMillis(1));
		task.setScheduleConstraint(ConstraintType.Kind.SNET, start);
		task.getCurrentSchedule().setStart(start);
		var resource = project.getResourcePool().createScriptedResource();
		resource.setName("Resource");
		project.recalculate();

		String midnight = "2030-06-03T00:00:00";
		var dates = List.of(midnight, midnight, midnight);
		// The model accepts floating times in a US spring gap and fall overlap.
		var taskDates = dateOnly ? dates : List.of("2030-06-03T17:00:00", "2026-03-08T02:30:00", "2030-06-03T23:59:00");
		var resourceDates = dateOnly ? dates : List.of("2030-06-03T00:01:00", "2026-11-01T01:30:00", "2030-06-04T00:00:00");
		setCustomDates(task, taskDates, dateOnly);
		setCustomDates(resource, resourceDates, dateOnly);
		assertCustomDates(project, taskDates, resourceDates, start, "before save");
		String xml = mspdi(project);
		assertCustomXml(xml, taskDates, resourceDates, "MSPDI");
		assertCustomDates(importMspdi(xml), taskDates, resourceDates, start, "MSPDI reopen");

		for (int generation = 1; generation <= 2; generation++) {
			Project.activateCalendarOption(project);
			var writer = new MpoFileImporter();
			writer.setFileName(file.toString());
			writer.setProject(project);
			writer.exportFile();
			String route = "MPO " + file.getFileName() + " generation " + generation;
			assertCustomXml(contentXml(Files.readAllBytes(file)), taskDates, resourceDates, route);
			var reader = new MpoFileImporter();
			reader.setFileName(file.toString());
			reader.importFile();
			project = reader.getProject();
			assertCustomDates(project, taskDates, resourceDates, start, route);
		}
	}

	private static void setCustomDates(CustomFields owner, List<String> values, boolean dateOnly) throws Exception {
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		var ids = List.of("Field.customDate1", "Field.customStart1", "Field.customFinish1");
		for (int i = 0; i < ids.size(); i++) {
			var field = FieldDictionary.getInstance().getFieldFromId(ids.get(i));
			var input = new java.util.Date(epochMilli(LocalDateTime.parse(values.get(i))));
			if (dateOnly) field.setText(owner, field.getFormat(owner).format(input), context);
			else field.setValue(owner, MspdiDefaultTimeZoneTest.class, input, context);
		}
		owner.setCustomText(0, "control");
		owner.setCustomNumber(0, 2.75);
	}

	private static void assertCustomDates(Project project, List<String> taskDates, List<String> resourceDates,
		long start, String route) {
		Project.activateCalendarOption(project);
		project.recalculate();
		var task = (NormalTask) project.findByUniqueId(91);
		assertEquals(start, task.getStart(), route + " task start");
		assertEquals(start + TimeUnit.HOURS.toMillis(1), task.getEnd(), route + " task finish");
		assertCustomFields(task, taskDates, route + " task");
		assertCustomFields(ResourcePool.findResourceByName("Resource", project.getResourcePool()),
			resourceDates, route + " resource");
	}

	private static void assertCustomFields(CustomFields owner, List<String> expected, String route) {
		assertEquals(expected.stream().map(LocalDateTime::parse).map(MspdiDefaultTimeZoneTest::epochMilli).toList(),
			List.of(owner.getCustomDate(0), owner.getCustomStart(0), owner.getCustomFinish(0)), route);
		assertEquals(List.of(0L, 0L, 0L),
			List.of(owner.getCustomDate(1), owner.getCustomStart(1), owner.getCustomFinish(1)), route);
		assertEquals("control", owner.getCustomText(0), route);
		assertEquals(2.75, owner.getCustomNumber(0), route);
	}

	private static void assertCustomXml(String xml, List<String> task, List<String> resource, String route) throws Exception {
		Element root = MspdiProjectBoundary.parseSecureDocument(xml.getBytes(StandardCharsets.UTF_8)).getDocumentElement();
		// MSPDI Date1 / Start1 / Finish1 have distinct field IDs for each owner type.
		assertCustomXml(root, "Task", List.of("188743945", "188743732", "188743733"), task, route);
		assertCustomXml(root, "Resource", List.of("205521069", "205520998", "205521003"), resource, route);
	}

	private static void assertCustomXml(Element root, String kind, List<String> ids, List<String> expected, String route) {
		String ns = root.getNamespaceURI();
		Map<String, String> actual = new HashMap<>();
		var nodes = root.getElementsByTagNameNS(ns, kind);
		for (int i = 0; i < nodes.getLength(); i++) {
			Element owner = (Element) nodes.item(i);
			if (!kind.equals(MspdiProjectBoundary.childText(owner, "Name", ns))) continue;
			var fields = owner.getElementsByTagNameNS(ns, "ExtendedAttribute");
			for (int j = 0; j < fields.getLength(); j++) {
				Element field = (Element) fields.item(j);
				String id = MspdiProjectBoundary.childText(field, "FieldID", ns);
				assertTrue(!actual.containsKey(id), route + " duplicate " + id);
				actual.put(id, MspdiProjectBoundary.childText(field, "Value", ns));
			}
		}
		assertEquals(expected, ids.stream().map(actual::get).toList(), route + " " + kind);
	}

	private static void assertDefaultTimes(String xml, String route) {
		assertTrue(xml.contains("<DefaultStartTime>09:00:00</DefaultStartTime>"), route + " DefaultStartTime");
		assertTrue(xml.contains("<DefaultFinishTime>18:00:00</DefaultFinishTime>"), route + " DefaultFinishTime");
		assertWorkingTimes(xml, route);
	}

	private static final java.util.regex.Pattern WORKING_TIME = java.util.regex.Pattern.compile(
		"<FromTime>(\\d\\d:\\d\\d):\\d\\d</FromTime>\\s*<ToTime>(\\d\\d:\\d\\d):\\d\\d</ToTime>");

	/**
	 * Calendar working times are floating times of day too. Samples written by an early build in
	 * Asia/Tokyo carried 17:00-21:00 and 22:00-02:00 for an 08:00-17:00 day, so typed dates moved
	 * to the neighbouring day; the fixture's weekday intervals must keep their wall-clock values.
	 */
	private static void assertWorkingTimes(String xml, String route) {
		java.util.Set<String> intervals = new java.util.TreeSet<>();
		java.util.regex.Matcher matcher = WORKING_TIME.matcher(xml);
		while (matcher.find())
			intervals.add(matcher.group(1) + "-" + matcher.group(2));
		assertEquals(java.util.Set.of("08:00-12:00", "13:00-17:00"), intervals, route + " working times");
	}

	private static String mspdi(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(new MicrosoftImporter().saveProject(project, output));
		return output.toString(StandardCharsets.UTF_8);
	}

	private static byte[] mpo(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, output));
		return output.toByteArray();
	}

	private static String contentXml(byte[] mpo) throws Exception {
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(mpo), StandardCharsets.UTF_8)) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				if ("content.xml".equals(entry.getName()))
					return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
		}
		throw new AssertionError("MPO archive has no content.xml");
	}

	private static String readLog(Path log) {
		try {
			return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
		} catch (java.io.IOException e) {
			return "worker log unavailable: " + e;
		}
	}
}
