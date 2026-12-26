/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.options.CalendarOption;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Two documents with different day lengths never convert with each other's units (#3434). */
class MspdiDocumentUnitsTest {
	private static final double HOUR = 3_600_000D;
	private static final Pattern CURRENT_DATE = Pattern.compile("<CurrentDate>([^<]+)</CurrentDate>");

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void consecutiveDocumentsKeepTheirOwnUnitsAlsoAfterAFailedExport() throws Exception {
		Project six = project(6D);
		Project ten = project(10D);
		CalendarOption previous = CalendarOption.getInstance();
		try {
			CalendarOption.setInstance(six.getCalendarOption());
			String sixXml = export(six);
			String tenXml = export(ten);
			CalendarOption.setInstance(ten.getCalendarOption());
			assertEquals(stableExport(sixXml), stableExport(export(six)), "the active document must not change the export");
			assertEquals(stableExport(tenXml), stableExport(export(ten)));

			assertThrows(IOException.class, () -> new MSPDISerializer().saveProjectOrThrow(six, new OutputStream() {
				@Override public void write(int value) throws IOException {
					throw new IOException("disk full");
				}
			}));
			assertSame(ten.getCalendarOption(), CalendarOption.getInstance());
			assertEquals(stableExport(tenXml), stableExport(export(ten)), "a failed export of another document leaves nothing behind");

			assertUnits(read(sixXml), 6D);
			assertUnits(read(tenXml), 10D);
			assertUnits(read(sixXml), 6D);
		} finally {
			CalendarOption.setInstance(previous);
		}
	}

	@Test
	void onlyTheWriterGeneratedSecondMayDiffer() {
		String first = "<Project><CurrentDate>2030-06-03T08:00:00</CurrentDate>"
			+ "<MinutesPerDay>360</MinutesPerDay></Project>";
		String next = first.replace("08:00:00", "08:00:01");
		assertNotEquals(first, next);
		assertEquals(stableExport(first), stableExport(next));
		assertNotEquals(stableExport(first), stableExport(next.replace("360", "600")));
		assertThrows(AssertionError.class, () -> stableExport(first.replace("CurrentDate", "StatusDate")));
	}

	/** MPXJ supplies CurrentDate from LocalDateTime.now(), independently of the owning project's units. */
	private static String stableExport(String xml) {
		currentDate(xml);
		return CURRENT_DATE.matcher(xml).replaceFirst("<CurrentDate>writer-generated</CurrentDate>");
	}

	private static LocalDateTime currentDate(String xml) {
		var matcher = CURRENT_DATE.matcher(xml);
		assertTrue(matcher.find(), "MSPDI must include its generated CurrentDate");
		LocalDateTime value = LocalDateTime.parse(matcher.group(1));
		assertFalse(matcher.find(), "MSPDI must have exactly one generated CurrentDate");
		return value;
	}

	private static void assertUnits(Project project, double hoursPerDay) {
		assertEquals(hoursPerDay * 60D, project.getDurationDefaults().minutesPerDay(), 1e-9);
		NormalTask first = task(project, "First");
		assertEquals(2D * hoursPerDay * HOUR, first.getDurationMillis(), 1e-6);
		var link = (com.microproject.model.dependency.Dependency) task(project, "Second").getPredecessorList().get(0);
		assertEquals(hoursPerDay * HOUR, Duration.millis(link.getLag()), 1e-6);
	}

	private static Project project(double hoursPerDay) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("units", undo), undo);
		project.initialize(false, false);
		CalendarOption option = CalendarOption.getNewInstance();
		option.setHoursPerDay(hoursPerDay);
		project.setCalendarOption(option);
		project.setStartDate(Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("First");
		first.setDuration(Duration.getInstance(2D, TimeUnit.DAYS, project.getDurationDefaults()));
		NormalTask second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		second.setName("Second");
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS,
			Duration.getInstance(1D, TimeUnit.DAYS, project.getDurationDefaults()), null);
		project.recalculate();
		return project;
	}

	private static String export(Project project) throws Exception {
		var out = new ByteArrayOutputStream();
		LocalDateTime before = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
		new MSPDISerializer().saveProjectOrThrow(project, out);
		LocalDateTime after = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
		String xml = out.toString(StandardCharsets.UTF_8);
		LocalDateTime generated = currentDate(xml);
		assertTrue(!generated.isBefore(before) && !generated.isAfter(after),
			"MSPDI CurrentDate must be generated within this export: " + generated);
		return xml;
	}

	private static Project read(String xml) throws Exception {
		var reader = new MicrosoftImporter();
		reader.setFileName("units.xml");
		reader.setProjectFactory(ProjectFactory.getInstance());
		return reader.loadProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
	}

	private static NormalTask task(Project project, String name) {
		return project.getTaskList().stream().filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> name.equals(task.getName())).findFirst().orElseThrow();
	}
}
