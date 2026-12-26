/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.BaselineAssignmentProfile;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.BulkScheduleBuilder;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Issues #3348 and #3249: a whole project of 10,000 tasks with eleven baselines is saved, opened, saved under
 * another name, reopened, overwritten and opened again, and every baseline still holds what plain date arithmetic says.
 *
 * <p>It runs in processes of its own, because it needs more memory than the other tests get: 2 GB, what Java takes
 * by default on a computer with 8 GB.</p>
 */
class MpoLargeProjectRoundTripTest {
	private static final int TASKS = 10_000;
	private static final int SLOTS = 11;
	private static final int RESOURCES = 20;
	/** From this baseline on, nobody works on Fridays. */
	private static final int FRIDAYS_OFF = 5;
	private static final long HOUR = 3_600_000L;
	private static final LocalDate MONDAY = LocalDate.of(2030, 6, 3);

	@TempDir Path dir;

	@Test void tenThousandTasksWithElevenBaselinesSurviveSaveAsAndOverwrite() throws Exception {
		for (Step step : Step.values()) run(step);
	}

	private void run(Step step) throws Exception {
		Path log = dir.resolve(step + ".log");
		var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
				"-Xmx2g", "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8",
				"-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
				"-Dorg.apache.commons.logging.Log=org.apache.commons.logging.impl.Jdk14Logger"));
		String zone = System.getProperty("user.timezone");
		if (zone != null && !zone.isEmpty()) command.add("-Duser.timezone=" + zone);
		command.addAll(List.of("-cp", System.getProperty("java.class.path"), getClass().getName(), step.name(),
				dir.toString()));
		Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(process.waitFor(Duration.ofMinutes(10)), () -> step + " did not finish: " + output(log));
			assertEquals(0, process.exitValue(), () -> step + ": " + output(log));
			System.out.println(output(log));
		} finally {
			// Windows cannot delete the directory while the process still holds a file in it.
			process.destroyForcibly().waitFor(Duration.ofSeconds(10));
		}
	}

	/** Everything but the progress messages of the importer. */
	private static String output(Path log) {
		try {
			return String.join("\n", Files.readString(log).lines()
					.filter(line -> !line.startsWith("INFO") && !line.contains(" com.microproject.exchange.MicrosoftImporter ")
							&& !line.contains(" com.microproject.util.Environment ")).toList());
		} catch (IOException exception) {
			return exception.toString();
		}
	}

	/** Each step is a new process, as if the program had been closed in between. */
	private enum Step { SAVE, OPEN_AND_SAVE_AS, OVERWRITE, OPEN_AGAIN }

	public static void main(String[] args) throws Exception {
		Path first = Path.of(args[1], "first.mpo");
		Path second = Path.of(args[1], "second.mpo");
		Step step = Step.valueOf(args[0]);
		System.out.println("MEASURED " + step);
		Project project = step == Step.SAVE ? project() : open(step == Step.OPEN_AND_SAVE_AS ? first : second);
		check(project);
		if (step == Step.OPEN_AGAIN) {
			assertEquals("Overwritten plan", project.getName());
			return;
		}
		Path target = step == Step.SAVE ? first : second;
		if (step == Step.OVERWRITE) project.setName("Overwritten plan");
		save(project, target);
		reportSize(target);
	}

	private static Project project() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Large plan", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setName("Large plan");
		Project.activateCalendarOption(project);
		project.setStartDate(at(MONDAY, 8));
		WorkingCalendar week = WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		week.setName("Week");
		project.setWorkCalendar(week);
		List<ResourceImpl> resources = new ArrayList<>();
		for (int i = 0; i < RESOURCES; i++) {
			ResourceImpl resource = project.getResourcePool().newResourceInstance();
			resource.setName("Person " + i);
			resource.setStandardRate(new Rate(rate(i) / HOUR, TimeUnit.HOURS));
			resource.setBaseCalendar(week);
			resources.add(resource);
		}
		List<NormalTask> tasks = new ArrayList<>();
		List<Node> nodes = new ArrayList<>();
		for (int i = 0; i < TASKS; i++) {
			NormalTask task = new NormalTask(project);
			project.connectTask(task);
			task.setName("Task " + i);
			task.setRawDuration(8 * HOUR);
			tasks.add(task);
			nodes.add(NodeFactory.getInstance().createNode(task));
		}
		project.getTaskModel().add(null, nodes, NodeModel.NORMAL);
		for (int i = 0; i < RESOURCES; i++) {
			List<NormalTask> own = new ArrayList<>();
			for (int task = i; task < TASKS; task += RESOURCES) own.add(tasks.get(task));
			AssignmentService.getInstance().newAssignments(own, List.of(resources.get(i)), 1d, 0L, null, false);
		}
		BulkScheduleBuilder.initialize(project, false, false);
		for (int slot = 0; slot < SLOTS; slot++) {
			if (slot == FRIDAYS_OFF) {
				week.setWeekDay(5, WorkDay.getNonWorkingDay());
				week.invalidate();
			}
			for (int i = 0; i < TASKS; i++) {
				// What NormalTask.setDuration does; the method itself prepares an undo of the whole project each time.
				long duration = days(i, slot) * 8 * HOUR;
				tasks.get(i).setRawDuration(duration);
				tasks.get(i).getSchedulingRule().adjustRemainingDuration(tasks.get(i), duration, true);
				tasks.get(i).setFixedCost(fixedCost(i, slot));
			}
			project.recalculate();
			for (NormalTask task : tasks) task.saveCurrentToSnapshot(Integer.valueOf(slot));
		}
		return project;
	}

	private static int days(int task, int slot) {
		return 1 + (task + slot) % 9;
	}

	private static double fixedCost(int task, int slot) {
		return slot * 100 + 1 + task % 50;
	}

	private static double rate(int resource) {
		return 10 + resource;
	}

	/** The end of the last of the given working days, counted from the first Monday. */
	private static long finish(int days, boolean fridaysOff) {
		LocalDate day = MONDAY;
		for (int worked = 1; worked < days; worked++)
			do day = day.plusDays(1);
			while (day.getDayOfWeek().getValue() > (fridaysOff ? DayOfWeek.THURSDAY : DayOfWeek.FRIDAY).getValue());
		return at(day, 17);
	}

	/** The model reads wall times as if they were GMT. */
	private static long at(LocalDate day, int hour) {
		return LocalDateTime.of(day, LocalTime.of(hour, 0)).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private static void check(Project project) {
		long begin = System.nanoTime();
		int index = 0;
		for (var iterator = project.getTaskOutlineIterator(); iterator.hasNext(); index++) {
			NormalTask task = (NormalTask) (Task) iterator.next();
			assertEquals("Task " + index, task.getName());
			for (int slot = 0; slot < SLOTS; slot++) check(task, index, slot);
		}
		assertEquals(TASKS, index);
		report("compare", begin);
	}

	private static void check(NormalTask task, int index, int slot) {
		String where = "task " + index + " baseline " + slot + ": ";
		boolean fridaysOff = slot >= FRIDAYS_OFF;
		long hours = days(index, slot) * 8L;
		int resource = index % RESOURCES;
		assertEquals(at(MONDAY, 8), task.getBaselineStart(slot), where + "start");
		assertEquals(finish(days(index, slot), fridaysOff), task.getBaselineFinish(slot), where + "finish");
		assertEquals(hours * HOUR, com.microproject.datatype.Duration.millis(task.getBaselineDuration(slot)), where + "duration");
		assertEquals(hours * HOUR, task.getBaselineWork(slot, (FieldContext) null), where + "work");
		TaskSnapshot baseline = (TaskSnapshot) task.getSnapshot(Integer.valueOf(slot));
		assertEquals(fixedCost(index, slot), baseline.getFixedCost(), 0d, where + "fixed cost");
		assertEquals(hours * rate(resource) + fixedCost(index, slot),
				task.getBaselineCost(slot, (FieldContext) null), 1e-6, where + "cost");
		checkCalendar(baseline.getFixedCostCalendar(), fridaysOff, where + "task calendar");
		List<BaselineAssignmentProfile> profiles = baseline.captureBaselineProfiles(task, slot);
		assertEquals(1, profiles.size(), where + "assignments");
		assertEquals("Person " + resource, task.getProject().getResourcePool()
				.findById(profiles.getFirst().resourceUniqueId()).getName(), where + "resource");
		checkCalendar(profiles.getFirst().calendarCopy(), fridaysOff, where + "resource calendar");
	}

	private static void checkCalendar(WorkCalendar calendar, boolean fridaysOff, String where) {
		LocalDate friday = MONDAY.plusDays(4);
		assertEquals(8 * HOUR, calendar.compare(at(friday, 0), at(friday.minusDays(1), 0), false), where + ", Thursday");
		assertEquals(fridaysOff ? 0L : 8 * HOUR, calendar.compare(at(friday.plusDays(1), 0), at(friday, 0), false),
				where + ", Friday");
	}

	private static void save(Project project, Path file) throws Exception {
		long begin = System.nanoTime();
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		report("save", begin);
	}

	private static Project open(Path file) throws Exception {
		long begin = System.nanoTime();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		Project project = reader.getProject();
		Project.activateCalendarOption(project);
		report("open", begin);
		return project;
	}

	private static void reportSize(Path file) throws Exception {
		long total = 0;
		try (var zip = new ZipFile(file.toFile())) {
			for (var entry : Collections.list(zip.entries())) {
				total += entry.getSize();
				if (entry.getSize() >= 1_000_000)
					System.out.printf("MEASURED %s: %,d bytes%n", entry.getName(), entry.getSize());
			}
		}
		System.out.printf("MEASURED all entries: %,d bytes, file: %,d bytes%n", total, Files.size(file));
	}

	private static void report(String step, long begin) {
		System.out.printf("MEASURED %s: %.1f s%n", step, (System.nanoTime() - begin) / 1e9);
	}
}
