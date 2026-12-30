/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.mspdi.MSPDIWriter;

import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.testsupport.OpenedProjectContext;

/** The amounts of a cost resource without a rate, which Microsoft Project keeps on each assignment (#3290). */
class CostResourceAmountImportTest {
	private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 3, 2, 8, 0);
	private static final LocalDateTime FRIDAY = LocalDateTime.of(2026, 3, 6, 17, 0);
	/** Task name, cost, actual cost, fixed cost of the task.  An actual cost is the share of the week gone by. */
	private static final Object[][] TASKS = {
		{ "Planned", 500.0D, 0.0D, 0.0D },
		{ "Started", 800000.40D, 400000.20D, 25.0D },
		{ "Done", 300.0D, 300.0D, 0.0D },
		{ "Quarter", 100.0D, 25.0D, 0.0D },
		{ "Free", 0.0D, 0.0D, 10.0D },
	};

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void openingXmlKeepsTheAmounts(@TempDir Path directory) throws Exception {
		Project project = openXml(write(microsoftFile(), directory.resolve("microsoft.xml")));

		assertAmounts(project);

		// The amount is the units, so it stays editable.
		Assignment assignment = (Assignment) tasks(project).getFirst().getAssignments().getFirst();
		assignment.forceUnits(700.0D);
		assertEquals(700.0D, assignment.getCost(null), 0.005D);
	}

	@Test
	void savingToMpoAndXmlKeepsTheAmounts(@TempDir Path directory) throws Exception {
		Project project = openXml(write(microsoftFile(), directory.resolve("microsoft.xml")));

		Path mpo = directory.resolve("saved.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(mpo.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(mpo.toString());
		reader.importFile();
		opened.open(reader.getProject());
		assertAmounts(reader.getProject());

		Path xml = directory.resolve("saved.xml");
		var xmlWriter = new MicrosoftImporter();
		xmlWriter.setProject(project);
		xmlWriter.setFileName(xml.toString());
		xmlWriter.exportFile();
		assertAmounts(openXml(xml));
	}

	/** An MPP file is read into the same MPXJ model and imported by the same steps. */
	@Test
	void anMppFileGoesTheSameWay() throws Exception {
		ProjectFile source = microsoftFile();
		source.getProjectProperties().setMppFileType(Integer.valueOf(14));
		MspImporter importer = new MspImporter();
		importer.mpxProjectFile = source;

		Project project = load(importer);
		opened.open(project);

		assertAmounts(project);
		assertTrue(importer.getImportWarnings().isEmpty(), () -> String.valueOf(importer.getImportWarnings()));
	}

	@Test
	void saysSoWhenAnAmountCannotBeKept() throws Exception {
		ProjectFile source = microsoftFile();
		// More spent than the whole amount has no place in price times units.
		org.mpxj.ResourceAssignment overrun = source.getResourceAssignments().get(2);
		overrun.setActualCost(Double.valueOf(450.0D));
		MspImporter importer = new MspImporter();
		importer.mpxProjectFile = source;

		load(importer);

		assertTrue(importer.getImportWarnings().stream().anyMatch(warning -> warning.contains("Done (Travel)")),
			() -> String.valueOf(importer.getImportWarnings()));
	}

	/** Keeping an amount must not move what the file says about progress. */
	@Test
	void theAmountsDoNotChangeTheProgressOfTheFile(@TempDir Path directory) throws Exception {
		for (int taskPercent : new int[] { 0, 50, 100 })
			for (double actual : new double[] { 0.0D, 40.0D, 100.0D, 200.0D }) {
				Project without = openXml(write(mixedFile(taskPercent, 0.0D, 0.0D), directory.resolve("without.xml")));
				Project with = openXml(write(mixedFile(taskPercent, 200.0D, actual), directory.resolve("with.xml")));

				assertEquals(progress(without), progress(with), taskPercent + "% task, actual cost " + actual);
			}
	}

	/** An actual cost the progress of the file does not explain is named, and the progress stays. */
	@Test
	void anActualCostThatDoesNotFollowTheProgressIsNamed() throws Exception {
		// The whole amount spent on a half finished task, and an amount spent on a task not started.
		for (Object[] state : new Object[][] { { 50, 200.0D }, { 0, 40.0D } }) {
			MspImporter importer = new MspImporter();
			importer.mpxProjectFile = mixedFile((Integer) state[0], 200.0D, (Double) state[1]);

			Project project = load(importer);
			opened.open(project);

			assertEquals((Integer) state[0] / 100.0D, tasks(project).getLast().getPercentComplete(), 1.0e-6);
			assertTrue(importer.getImportWarnings().stream()
				.anyMatch(warning -> warning.contains("Mixed (Travel): 200.0 / " + state[1])),
				() -> String.valueOf(importer.getImportWarnings()));
		}
	}

	@Test
	void theWarningIsShownOnce() throws Exception {
		List<Object> shown = new ArrayList<>();
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Alert.setPresenter(new AlertPresenter() {
			@Override public void warn(Object message, Object parent) { shown.add(message); }
			@Override public void error(Object message, Object parent) { }
			@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
			@Override public int confirm(Object message) { return Alert.NO_OPTION; }
			@Override public boolean okCancel(Object message) { return true; }
			@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
		});
		try {
			MspImporter importer = new MspImporter();
			importer.mpxProjectFile = mixedFile(0, 200.0D, 40.0D);
			opened.open(load(importer));

			assertEquals(importer.getImportWarnings(), shown);
			assertEquals(1, shown.size());
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(clientSide);
		}
	}

	/** A task with work, and an amount of the cost resource on it. */
	private static ProjectFile mixedFile(int percent, double cost, double actual) {
		ProjectFile file = microsoftFile();
		org.mpxj.Resource travel = file.getResources().stream().filter(r -> "Travel".equals(r.getName()))
			.findFirst().orElseThrow();
		org.mpxj.Resource worker = file.addResource();
		worker.setName("Worker");
		org.mpxj.Task task = file.addTask();
		task.setName("Mixed");
		task.setStart(MONDAY);
		task.setFinish(FRIDAY);
		task.setDuration(Duration.getInstance(5, TimeUnit.DAYS));
		task.setPercentageComplete(Double.valueOf(percent));
		org.mpxj.ResourceAssignment work = task.addResourceAssignment(worker);
		org.mpxj.ResourceAssignment amount = task.addResourceAssignment(travel);
		for (org.mpxj.ResourceAssignment assignment : List.of(work, amount)) {
			assignment.setStart(MONDAY);
			assignment.setFinish(FRIDAY);
			assignment.setUnits(Double.valueOf(100.0D));
		}
		work.setWork(Duration.getInstance(40, TimeUnit.HOURS));
		work.setActualWork(Duration.getInstance(40 * percent / 100.0D, TimeUnit.HOURS));
		work.setRemainingWork(Duration.getInstance(40 - 40 * percent / 100.0D, TimeUnit.HOURS));
		amount.setWork(Duration.getInstance(0, TimeUnit.HOURS));
		amount.setCost(Double.valueOf(cost));
		amount.setActualCost(Double.valueOf(actual));
		amount.setRemainingCost(Double.valueOf(cost - actual));
		if (percent > 0 || actual > 0.0D) {
			task.setActualStart(MONDAY);
			work.setActualStart(MONDAY);
			amount.setActualStart(MONDAY);
		}
		if (percent == 50) {
			LocalDateTime stop = LocalDateTime.of(2026, 3, 4, 12, 0);
			work.setStop(stop);
			amount.setStop(stop);
		}
		if (percent == 100) {
			task.setActualFinish(FRIDAY);
			work.setActualFinish(FRIDAY);
			amount.setActualFinish(FRIDAY);
		}
		return file;
	}

	private static String progress(Project project) {
		NormalTask task = tasks(project).getLast();
		StringBuilder line = new StringBuilder("task " + task.getPercentComplete() + " " + task.getActualStart() + " "
			+ task.getActualFinish() + " " + task.getStop() + " " + task.getDurationMillis() + " " + task.getStart()
			+ " " + task.getEnd());
		for (Object value : task.getAssignments()) {
			Assignment assignment = (Assignment) value;
			if (((ResourceImpl) assignment.getResource()).getResourceTypeKind() == ResourceType.Kind.COST) continue;
			line.append("; work ").append(assignment.getPercentComplete()).append(' ').append(assignment.getActualStart())
				.append(' ').append(assignment.getStop()).append(' ').append(assignment.getWork(null)).append(' ')
				.append(assignment.getActualWork(null));
		}
		return line.toString();
	}

	@Test
	void manualWorkActualCostMustNotDisappearSilently(@TempDir Path directory) throws Exception {
		Path xml = directory.resolve("manual.xml");
		String body = """
		    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
		    <Project xmlns="http://schemas.microsoft.com/project">
		      <SaveVersion>14</SaveVersion><ScheduleFromStart>1</ScheduleFromStart>
		      <StartDate>2026-03-02T08:00:00</StartDate><MinutesPerDay>480</MinutesPerDay>
		      <EditableActualCosts>1</EditableActualCosts>
		      <Tasks><Task><UID>1</UID><ID>1</ID><Name>ManualCostTask</Name><OutlineLevel>1</OutlineLevel>
		        <Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish>
		        <Duration>PT8H0M0S</Duration><PercentComplete>100</PercentComplete><PercentWorkComplete>100</PercentWorkComplete>
		        <Cost>17321</Cost><ActualStart>2026-03-02T08:00:00</ActualStart><ActualFinish>2026-03-02T17:00:00</ActualFinish>
		        <ActualDuration>PT8H0M0S</ActualDuration><ActualCost>17321</ActualCost><ActualWork>PT8H0M0S</ActualWork>
		        <RemainingCost>0</RemainingCost><RemainingWork>PT0H0M0S</RemainingWork><Work>PT8H0M0S</Work>
		      </Task></Tasks>
		      <Resources><Resource><UID>1</UID><ID>1</ID><Name>ManualCostWorker</Name><Type>1</Type>
		        <IsCostResource>0</IsCostResource><MaxUnits>1</MaxUnits><StandardRate>50</StandardRate><StandardRateFormat>2</StandardRateFormat>
		      </Resource></Resources>
		      <Assignments><Assignment><UID>1</UID><TaskUID>1</TaskUID><ResourceUID>1</ResourceUID>
		        <PercentWorkComplete>100</PercentWorkComplete><ActualCost>17321</ActualCost>
		        <ActualFinish>2026-03-02T17:00:00</ActualFinish><ActualStart>2026-03-02T08:00:00</ActualStart>
		        <ActualWork>PT8H0M0S</ActualWork><Cost>17321</Cost>
		        <Finish>2026-03-02T17:00:00</Finish><RemainingCost>0</RemainingCost><RemainingWork>PT0H0M0S</RemainingWork>
		        <Start>2026-03-02T08:00:00</Start><Units>1</Units><Work>PT8H0M0S</Work>
		      </Assignment></Assignments>
		    </Project>
		    """;
		java.nio.file.Files.writeString(xml, body);
		var independent = new org.mpxj.reader.UniversalProjectReader().read(xml.toFile());
		var original = independent.getResourceAssignments().getFirst();
		assertEquals("ManualCostWorker", original.getResource().getName());
		assertEquals(173.21D, original.getActualCost().doubleValue(), 0.005D, "independent source actual cost");
		assertEquals(173.21D, original.getCost().doubleValue(), 0.005D, "independent source total cost");
		var importer = new MspImporter();
		Project project = importer.importProject(xml.toString(), (value, label) -> {});
		opened.open(project);
		Assignment imported = manualCostWorker(project);
		double actual = imported.getActualCost(null);
		Path mpo = directory.resolve("saved.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project); writer.setFileName(mpo.toString()); writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance()); reader.setFileName(mpo.toString()); reader.importFile();
		opened.open(reader.getProject());
		Assignment reopened = manualCostWorker(reader.getProject());
		double roundtrip = reopened.getActualCost(null);
		var warnings = importer.getImportWarnings();
		String diagnostic = "source=173.21 imported=" + actual + " reopened=" + roundtrip + " warnings=" + warnings;
		System.out.println(diagnostic);
		assertTrue((Math.abs(actual - 173.21D) < 0.005D && Math.abs(roundtrip - 173.21D) < 0.005D)
		    || warnings.stream().anyMatch(w -> w.contains("ManualCostWorker") && w.contains("173.21")), diagnostic);
	}

	private static Assignment manualCostWorker(Project project) {
		for (NormalTask task : tasks(project))
		    if ("ManualCostTask".equals(task.getName()))
		        for (Object value : task.getAssignments())
		            if (value instanceof Assignment a && "ManualCostWorker".equals(a.getResource().getName()))
		                return a;
		throw new AssertionError("Missing ManualCostTask/ManualCostWorker assignment");
	}

	private static Project load(MspImporter importer) throws Exception {
		java.lang.reflect.Method load = MspImporter.class.getDeclaredMethod("importProject_", MspImporter.ProgressClosure.class);
		load.setAccessible(true);
		return (Project) load.invoke(importer, (MspImporter.ProgressClosure) (value, label) -> { });
	}

	private static void assertAmounts(Project project) {
		double total = 0.0D;
		double expectedTotal = 0.0D;
		List<NormalTask> tasks = tasks(project);
		assertEquals(TASKS.length, tasks.size());
		for (int index = 0; index < TASKS.length; index++) {
			Object[] expected = TASKS[index];
			NormalTask task = tasks.get(index);
			double cost = (Double) expected[1];
			double actual = (Double) expected[2];
			double fixed = (Double) expected[3];
			Assignment assignment = (Assignment) task.getAssignments().getFirst();
			assertEquals(ResourceType.Kind.COST, ((ResourceImpl) assignment.getResource()).getResourceTypeKind());
			assertEquals(cost, assignment.getCost(null), 0.005D, expected[0] + " cost");
			assertEquals(actual, assignment.getActualCost(null), 0.005D, expected[0] + " actual cost");
			assertEquals(cost - actual, assignment.getRemainingCost(null), 0.005D, expected[0] + " remaining cost");
			assertEquals(cost + fixed, task.getCost(null), 0.005D, expected[0] + " task cost");
			total += task.getCost(null);
			expectedTotal += cost + fixed;
		}
		assertEquals(expectedTotal, total, 0.01D, "project total");
	}

	private static List<NormalTask> tasks(Project project) {
		List<NormalTask> tasks = new ArrayList<>();
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();)
			if (iterator.next() instanceof NormalTask task && !task.isSummary()) tasks.add(task);
		return tasks;
	}

	private static List<Assignment> assignments(Project project) {
		return tasks(project).stream().map(task -> (Assignment) task.getAssignments().getFirst()).toList();
	}

	/** A file as Microsoft Project writes one: no rate on the cost resource, an amount on each assignment. */
	private static ProjectFile microsoftFile() {
		ProjectFile file = new ProjectFile();
		file.getProjectProperties().setStartDate(MONDAY);
		file.getProjectProperties().setMinutesPerDay(Integer.valueOf(480));
		org.mpxj.ProjectCalendar calendar = file.addDefaultBaseCalendar();
		file.getProjectProperties().setDefaultCalendar(calendar);
		org.mpxj.Resource travel = file.addResource();
		travel.setName("Travel");
		travel.setType(org.mpxj.ResourceType.COST);
		for (Object[] row : TASKS) {
			org.mpxj.Task task = file.addTask();
			task.setName((String) row[0]);
			task.setStart(MONDAY);
			task.setFinish(FRIDAY);
			task.setDuration(Duration.getInstance(5, TimeUnit.DAYS));
			task.setFixedCost((Double) row[3]);
			double cost = (Double) row[1];
			double actual = (Double) row[2];
			org.mpxj.ResourceAssignment assignment = task.addResourceAssignment(travel);
			assignment.setStart(MONDAY);
			assignment.setFinish(FRIDAY);
			assignment.setUnits(Double.valueOf(100.0D));
			assignment.setWork(Duration.getInstance(0, TimeUnit.HOURS));
			assignment.setCost(Double.valueOf(cost));
			assignment.setRemainingCost(Double.valueOf(cost - actual));
			if (actual > 0.0D) {
				assignment.setActualCost(Double.valueOf(actual));
				// Microsoft Project gives the progress on the task and on the assignment.
				double share = actual / cost;
				task.setPercentageComplete(Double.valueOf(100.0D * share));
				task.setActualStart(MONDAY);
				assignment.setActualStart(MONDAY);
				if (share == 1.0D) {
					task.setActualFinish(FRIDAY);
					assignment.setActualFinish(FRIDAY);
				} else {
					assignment.setStop(share == 0.5D ? LocalDateTime.of(2026, 3, 4, 12, 0)
						: LocalDateTime.of(2026, 3, 3, 10, 0));
				}
			}
		}
		return file;
	}

	private static Path write(ProjectFile file, Path path) throws Exception {
		new MSPDIWriter().write(file, path.toFile());
		return path;
	}

	private Project openXml(Path path) throws Exception {
		var reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
