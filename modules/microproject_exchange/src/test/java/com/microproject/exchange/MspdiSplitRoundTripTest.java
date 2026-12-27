/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;

import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ScheduleService;
import com.microproject.schedule.SchedulingType;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class MspdiSplitRoundTripTest {
	private static final long HOUR = 3_600_000L;
	private static final String MONDAY = "2026-06-08T08:00:00Z";
	private static final String MSPDI = "http://schemas.microsoft.com/project";
	private static final String TASK = "Manually split task";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@ValueSource(strings = {MONDAY, "2026-10-29T08:00:00Z"})
	void exportedTaskSplitKeepsFinishAndWorkingSegmentsThroughStandaloneMspdi(String date) throws Exception {
		Project source = project(date, false);
		NormalTask original = task(source);
		assertFalse(original.hasRealAssignments());
		assertEquals(2, original.getManualTaskSplitIntervals().size());
		assertEquals(3, segments(original).size());
		byte[] xml = export(source);
		var document = MspdiProjectBoundary.parseSecureDocument(xml);
		Element sourceTask = (Element) document.getElementsByTagNameNS(MSPDI, "Task").item(0);
		assertEquals(original.getEnd(), MspdiProjectBoundary.parseWallTime(field(sourceTask, "Finish")),
			"the task-level Finish is already correct");

		Project restored = reopen(xml);
		assertSameSplit(original, task(restored));
		assertSameSplit(original, task(reopen(export(restored))));
		assertEquals(2, original.getManualTaskSplitIntervals().size(), "export must not modify the live project");

		Element assignment = assignmentElement(xml);
		assertEquals(Integer.toString(EnterpriseResource.UNASSIGNED_ID), field(assignment, "ResourceUID"));
		assertEquals("0", field(assignment, "WorkContour"));
		assertEquals(original.getEnd(), MspdiProjectBoundary.parseWallTime(field(assignment, "Finish")));
		assertRemainingRows(original, assignment, original.getRemainingWork());
	}

	private static void assertRemainingRows(NormalTask original, Element assignment, long expected) {
		var rows = assignment.getElementsByTagNameNS(MSPDI, "TimephasedData");
		assertTrue(rows.getLength() >= 3, "standard assignment rows carry work over all three task segments");
		long remaining = 0L;
		for (int row = 0; row < rows.getLength(); row++) {
			Element data = (Element) rows.item(row);
			assertEquals("1", field(data, "Type"), "the unstarted task has remaining work, not actual work");
			assertEquals("2", field(data, "Unit"), "daily standard MSPDI time unit");
			long start = MspdiProjectBoundary.parseWallTime(field(data, "Start"));
			long finish = MspdiProjectBoundary.parseWallTime(field(data, "Finish"));
			assertTrue(segments(original).stream().anyMatch(span -> start >= span.start() && finish <= span.end()),
				"a row must carry no work in either task gap");
			remaining += Duration.parse(field(data, "Value")).toMillis();
		}
		assertEquals(expected, remaining);
	}

	@ParameterizedTest
	@CsvSource({"1, FIXED_UNITS", "2, FIXED_UNITS", "1, FIXED_WORK", "2, FIXED_WORK"})
	void namedWorkersKeepBothGapsAndIndividualWorkOverTwoXmlSaves(int workers, SchedulingType.Kind mode) throws Exception {
		Project source = project(MONDAY, workers, mode, true);
		NormalTask original = task(source);
		assertEquals(3, segments(original).size());
		assertEquals(40L * HOUR * workers, original.getWork(null));
		byte[] embedded = MpoSidecarJson.serializeProjectXml(source);
		assertEquals(0, MspdiProjectBoundary.parseSecureDocument(embedded)
			.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength());
		Project current = source;
		for (int pass = 0; pass < 2; pass++) {
			byte[] xml = export(current);
			current = reopen(xml);
			NormalTask restored = task(current);
			assertSameSplit(original, restored);
			assertEquals(mode.code(), restored.getSchedulingType());
			var names = new java.util.TreeSet<String>();
			for (Object raw : restored.getAssignments()) {
				Assignment worker = (Assignment) raw;
				names.add(worker.getResource().getName());
				assertEquals(1D, worker.getUnits());
				assertEquals(40L * HOUR, worker.getWork(null));
				assertEquals(0L, worker.getActualWork(null));
				assertEquals(40L * HOUR, worker.getRemainingWork());
				var expected = original.getEffectiveWorkCalendar().getConcreteInstance();
				var actual = worker.getEffectiveWorkCalendar().getConcreteInstance();
				for (long day = original.getStart(); day < original.getEnd(); day += 24 * HOUR)
					assertEquals(expected.getWorkDay(day).getWorkingHours(), actual.getWorkDay(day).getWorkingHours());
			}
			assertEquals(workers, names.size());
			var assignments = MspdiProjectBoundary.parseSecureDocument(xml).getElementsByTagNameNS(MSPDI, "Assignment");
			assertEquals(workers, assignments.getLength());
			for (int i = 0; i < workers; i++) {
				assertTrue(names.contains("Worker" + i));
				Element assignment = (Element) assignments.item(i);
				assertEquals(original.getEnd(), MspdiProjectBoundary.parseWallTime(field(assignment, "Finish")));
				assertRemainingRows(original, assignment, 40L * HOUR);
			}
		}
		assertEquals(2, original.getManualTaskSplitIntervals().size());
	}

	@Test
	void unsplitWorkersKeepTheirExistingExport() throws Exception {
		Project source = project(MONDAY, 2, SchedulingType.Kind.FIXED_UNITS, false);
		assertTrue(task(source).getTaskSplitIntervals().isEmpty());
		assertNoWorkerProjected(source);
	}

	@Test
	void onePartTimeWorkerPreventsPartialProjectionOfTheOther() throws Exception {
		Project source = project(MONDAY, 2);
		((Assignment) task(source).getAssignments().iterator().next()).forceUnits(0.5D);
		assertNoWorkerProjected(source);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void aCalendarOverrideInAGapDoesNotRedistributeWork(boolean onTask) throws Exception {
		Project source = project(MONDAY, 2);
		NormalTask task = task(source);
		var calendar = WorkingCalendar.getInstanceBasedOn(source.getEffectiveWorkCalendar());
		calendar.setName("Personal day off");
		long tuesday = Instant.parse("2026-06-09T00:00:00Z").toEpochMilli();
		calendar.addOrReplaceException(new WorkDay(tuesday, tuesday));
		Assignment worker = (Assignment) task.getAssignments().iterator().next();
		if (onTask) task.setWorkCalendar(calendar);
		else worker.getResource().setWorkCalendar(calendar);
		assertTrue(source.getEffectiveWorkCalendar().getConcreteInstance().getWorkDay(tuesday).isWorking());
		assertFalse(worker.getEffectiveWorkCalendar().getConcreteInstance().getWorkDay(tuesday).isWorking());
		assertNoWorkerProjected(source);
	}

	private static void assertNoWorkerProjected(Project source) throws Exception {
		var standalone = MspdiProjectBoundary.parseSecureDocument(export(source))
			.getElementsByTagNameNS(MSPDI, "Assignment");
		var embedded = MspdiProjectBoundary.parseSecureDocument(MpoSidecarJson.serializeProjectXml(source))
			.getElementsByTagNameNS(MSPDI, "Assignment");
		assertEquals(2, standalone.getLength());
		for (int i = 0; i < 2; i++) {
			Element xml = (Element) standalone.item(i);
			Element nativeRow = (Element) embedded.item(i);
			assertEquals(((Assignment) List.copyOf(task(source).getAssignments()).get(i)).getEnd(),
				MspdiProjectBoundary.parseWallTime(field(xml, "Finish")));
			assertEquals(nativeRow.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength(),
				xml.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength());
		}
	}

	@Test
	void splitProjectionIsNotWrittenToTheNativeMpoSnapshot() throws Exception {
		Project source = project(MONDAY, false);
		Element embedded = assignmentElement(MpoSidecarJson.serializeProjectXml(source));
		assertEquals("0", field(embedded, "WorkContour"));
		assertEquals(0, embedded.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength());
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(source, archive));
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		NormalTask nativeReload = task(reader.loadProject(new ByteArrayInputStream(archive.toByteArray())));
		assertEquals(task(source).getManualTaskSplitIntervals(), nativeReload.getManualTaskSplitIntervals());
		assertEquals(segments(task(source)), segments(nativeReload));
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void alreadyStartedTasksKeepTheExistingAssignmentExport(boolean staffed) throws Exception {
		Project source = project(MONDAY, staffed);
		NormalTask task = task(source);
		task.setPercentComplete(0.25D);
		assertEquals(staffed, task.hasRealAssignments());
		assertTrue(task.getActualWork(null) > 0L);
		Element standalone = assignmentElement(export(source));
		Element embedded = assignmentElement(MpoSidecarJson.serializeProjectXml(source));
		for (String field : List.of("ResourceUID", "WorkContour", "Start", "Work", "ActualWork", "RemainingWork"))
			assertEquals(field(embedded, field), field(standalone, field), "existing assignment " + field);
		assertEquals(task.getEnd(), MspdiProjectBoundary.parseWallTime(field(standalone, "Finish")),
			"a split assignment ends with its last work");
		assertTrue(MspdiProjectBoundary.parseWallTime(field(embedded, "Finish")) < task.getEnd(),
			"the native file keeps the gaps with the task only");
		assertEquals(embedded.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength(),
			standalone.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength());
	}

	@ParameterizedTest
	@ValueSource(longs = {100L, 1100L})
	void fractionalSecondsUseTheExistingScalarExportInsteadOfConflictingRows(long work) throws Exception {
		Project source = project(MONDAY, false);
		NormalTask split = task(source);
		Assignment implicit = (Assignment) split.getAssignments().iterator().next();
		implicit.forceUnits(work / (double) split.getDurationMillis());
		assertTrue(split.getWork(null) > 0L && split.getWork(null) % 1000L != 0L);
		Element standalone = assignmentElement(export(source));
		Element embedded = assignmentElement(MpoSidecarJson.serializeProjectXml(source));
		assertEquals(field(embedded, "Work"), field(standalone, "Work"));
		assertEquals(0, standalone.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength());
	}

	@Test
	void threeGapTaskKeepsFourSegmentsOverTwoXmlSaves() throws Exception {
		Project source = project(MONDAY, 1, null, true);
		NormalTask original = task(source);
		assertEquals(2, original.getManualTaskSplitIntervals().size(), "the fixture starts with two gaps");
		assertEquals(3, segments(original).size());
		var calendar = original.getEffectiveWorkCalendar();
		long third = calendar.add(original.getEnd(), -8L * HOUR, false);
		long afterThird = calendar.add(third, 8L * HOUR, false);
		DataFactoryUndoController undo = source.getUndoController();
		assertTrue(ScheduleService.getInstance().split(this, original, third, afterThird, undo.getEditSupport()));
		assertEquals(3, original.getManualTaskSplitIntervals().size());
		assertEquals(4, segments(original).size());
		Project current = source;
		for (int pass = 0; pass < 2; pass++) {
			current = reopen(export(current));
			NormalTask restored = task(current);
			assertEquals(4, segments(restored).size());
			assertEquals(segments(original), segments(restored));
			assertEquals(original.getStart(), restored.getStart());
			assertEquals(original.getEnd(), restored.getEnd());
			assertEquals(original.getWork(null), restored.getWork(null));
		}
	}

	@Test
	void taskLevelStopResumeDoesNotOverrideTimephasedSegments() throws Exception {
		Project source = project(MONDAY, 1, null, true);
		NormalTask original = task(source);
		byte[] xml = withStopResume(export(source), original);
		NormalTask restored = task(reopen(xml));
		assertEquals(3, segments(restored).size());
		assertEquals(segments(original), segments(restored),
			"TimephasedData describes every segment; a single Stop/Resume pair must not change them");
		assertEquals(original.getEnd(), restored.getEnd());
	}

	@Test
	void stopResumeWithoutTimephasedDataIsNotConvertedToASplit() throws Exception {
		Project source = project(MONDAY, 1, null, true);
		NormalTask original = task(source);
		String stripped = new String(export(source), StandardCharsets.UTF_8)
			.replaceAll("(?s)<TimephasedData>.*?</TimephasedData>", "");
		assertEquals(0, MspdiProjectBoundary.parseSecureDocument(stripped.getBytes(StandardCharsets.UTF_8))
			.getElementsByTagNameNS(MSPDI, "TimephasedData").getLength());
		NormalTask restored = task(reopen(withStopResume(stripped.getBytes(StandardCharsets.UTF_8), original)));
		assertEquals(1, segments(restored).size(), "documented limit: Stop/Resume alone creates no split segment");
		assertTrue(restored.getImportedTaskSplitIntervals().isEmpty());
	}

	/** Adds Stop (end of the first segment) and Resume (start of the second) to the split task's own element. */
	private static byte[] withStopResume(byte[] xml, NormalTask split) throws Exception {
		var document = MspdiProjectBoundary.parseSecureDocument(xml);
		var segments = segments(split);
		var format = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
		String stop = LocalDateTime.ofInstant(Instant.ofEpochMilli(segments.get(0).end()), ZoneOffset.UTC).format(format);
		String resume = LocalDateTime.ofInstant(Instant.ofEpochMilli(segments.get(1).start()), ZoneOffset.UTC).format(format);
		Element target = null;
		var tasks = document.getElementsByTagNameNS(MSPDI, "Task");
		for (int i = 0; i < tasks.getLength(); i++) {
			Element candidate = (Element) tasks.item(i);
			if (TASK.equals(field(candidate, "Name"))) target = candidate;
		}
		assertTrue(target != null, "the split task is present in the XML");
		Element finish = (Element) target.getElementsByTagNameNS(MSPDI, "Finish").item(0);
		Element stopElement = document.createElementNS(MSPDI, "Stop");
		stopElement.setTextContent(stop);
		Element resumeElement = document.createElementNS(MSPDI, "Resume");
		resumeElement.setTextContent(resume);
		target.insertBefore(resumeElement, finish.getNextSibling());
		target.insertBefore(stopElement, resumeElement);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		TransformerFactory.newInstance().newTransformer()
			.transform(new DOMSource(document), new StreamResult(out));
		byte[] result = out.toByteArray();
		Element written = null;
		var check = MspdiProjectBoundary.parseSecureDocument(result).getElementsByTagNameNS(MSPDI, "Task");
		for (int i = 0; i < check.getLength(); i++)
			if (TASK.equals(field((Element) check.item(i), "Name"))) written = (Element) check.item(i);
		assertEquals(stop, field(written, "Stop"));
		assertEquals(resume, field(written, "Resume"));
		return result;
	}

	private static void assertSameSplit(NormalTask before, NormalTask after) {
		assertEquals(before.getEnd(), after.getEnd(), "MSPDI reload must retain the finish after the gaps");
		assertEquals(before.getStart(), after.getStart());
		assertEquals(before.getDurationMillis(), after.getDurationMillis());
		assertEquals(before.getWork(null), after.getWork(null));
		assertEquals(before.getActualWork(null), after.getActualWork(null));
		assertEquals(before.getRemainingWork(), after.getRemainingWork());
		assertEquals(before.hasRealAssignments(), after.hasRealAssignments());
		assertEquals(before.getDurationMillis(), ((Assignment) after.getAssignments().iterator().next()).getDurationMillis(),
			"the assignment's duration, not just the visible task duration, excludes gaps");
		assertEquals(segments(before), segments(after));
		assertEquals(2, after.getImportedTaskSplitIntervals().size());
		assertTrue(after.getManualTaskSplitIntervals().isEmpty(), "standalone XML describes shape, not native provenance");
	}

	private Project project(String date, boolean staffed) throws Exception {
		return project(date, staffed ? 1 : 0);
	}

	private Project project(String date, int workers) throws Exception {
		return project(date, workers, null, true);
	}

	private Project project(String date, int workers, SchedulingType.Kind mode, boolean split) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("mspdi split", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		long start = Instant.parse(date).toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(TASK);
		task.setDuration(40L * HOUR);
		for (int i = 0; i < workers; i++) {
			var resource = project.getResourcePool().newResourceInstance();
			resource.setName("Worker" + i);
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project);
		}
		project.recalculate();
		if (workers > 1) {
			task.setDuration(40L * HOUR);
			project.recalculate();
		}
		if (mode != null) {
			task.setSchedulingType(mode);
			project.recalculate();
		}
		if (!split) return project;
		var calendar = task.getEffectiveWorkCalendar();
		long first = calendar.add(task.getStart(), 8L * HOUR, false);
		long afterFirst = calendar.add(first, 8L * HOUR, false);
		long second = calendar.add(afterFirst, 8L * HOUR, false);
		long afterSecond = calendar.add(second, 8L * HOUR, false);
		assertTrue(ScheduleService.getInstance().split(this, task, first, afterFirst, undo.getEditSupport()));
		assertTrue(ScheduleService.getInstance().split(this, task, second, afterSecond, undo.getEditSupport()));
		return project;
	}

	private static byte[] export(Project source) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		new MSPDISerializer().saveProjectOrThrow(source, bytes);
		return bytes.toByteArray();
	}

	private static Project reopen(byte[] xml) throws Exception {
		MicrosoftImporter reader = new MicrosoftImporter();
		reader.setFileName("split.xml");
		reader.setProjectFactory(ProjectFactory.getInstance());
		return reader.loadProject(new ByteArrayInputStream(xml));
	}

	private static Element assignmentElement(byte[] xml) throws Exception {
		var assignments = MspdiProjectBoundary.parseSecureDocument(xml).getElementsByTagNameNS(MSPDI, "Assignment");
		assertEquals(1, assignments.getLength());
		return (Element) assignments.item(0);
	}

	private static NormalTask task(Project project) {
		return project.getTaskList().stream().filter(t -> TASK.equals(t.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
	}

	private static String field(Element parent, String name) {
		return MspdiProjectBoundary.childText(parent, name, MSPDI);
	}

	private record Segment(long start, long end) { }

	private static List<Segment> segments(NormalTask task) {
		List<Segment> segments = new ArrayList<>();
		var calendar = task.getEffectiveWorkCalendar();
		task.consumeIntervals(interval -> {
			long start = calendar.adjustInsideCalendar(interval.getStart(), false);
			long end = calendar.adjustInsideCalendar(interval.getEnd(), true);
			if (calendar.compare(end, start, false) > 0L) segments.add(new Segment(start, end));
		});
		return segments;
	}
}
