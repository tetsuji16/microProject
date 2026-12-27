/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;

class Mpp14SplitTest {
	@Test
	void movesImportedContourPastGap() throws Exception {
		var path = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var model = new MspImporter().importProject(path.toString(), (v, l) -> {});
		var task = (com.microproject.model.task.NormalTask) model.findByUniqueId(17);
		long day = 86400000L;
		task.split(this, task.getStart() + day, task.getStart() + 2 * day);
		var out = new java.io.ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(model), out);
		var saved = new MPPReader().read(new java.io.ByteArrayInputStream(out.toByteArray()))
			.getTaskByUniqueID(17).getResourceAssignments().getFirst();
		var actual = saved.getRawTimephasedRemainingRegularWork().stream()
			.map(p -> p.getTotalAmount().getDuration()).filter(n -> n > 0).toList();
		var original = new MPPReader().read(path.toFile()).getTaskByUniqueID(17).getResourceAssignments().getFirst();
		assertEquals(original.getRawTimephasedRemainingRegularWork().stream()
			.map(p -> p.getTotalAmount().getDuration()).filter(n -> n > 0).toList(), actual);
		assertEquals(2, saved.getTask().getWorkSplits().size());
	}

	@Test
	void shapedImportedSplitMovesItsSuccessorWithoutLosingSourceProfile() throws Exception {
		Path source = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var project = new MspImporter().importProject(source.toString(), (v, l) -> {});
		var task = (com.microproject.model.task.NormalTask) project.findByUniqueId(17);
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		var successor = project.createScriptedTask();
		successor.setName("Contour successor");
		successor.setDuration(8L * 3_600_000L);
		com.microproject.model.dependency.DependencyService.getInstance().newDependency(task, successor,
			com.microproject.model.dependency.DependencyType.FS, 0L, this);
		project.recalculate();
		assertEquals(wall("2011-02-07T08:00:00"), task.getStart());
		assertEquals(wall("2011-02-18T17:00:00"), task.getEnd());
		assertEquals(wall("2011-02-21T08:00:00"), successor.getStart());
		assertEquals(198_000_000L, assignment.getWork(null));
		assertEquals(0L, assignment.getActualWork(null));
		assertEquals(198_000_000L, assignment.getRemainingWork());
		org.junit.jupiter.api.Assertions.assertTrue(assignment.hasImportedTimephasedWork());

		var undo = project.getUndoController();
		undo.discardAllEdits();
		var schedules = com.microproject.schedule.ScheduleService.getInstance();
		org.junit.jupiter.api.Assertions.assertTrue(schedules.split(
			this, task, wall("2011-02-08T08:00:00"), wall("2011-02-09T08:00:00"), undo.getEditSupport()));
		assertEquals(wall("2011-02-07T08:00:00"), task.getStart());
		assertEquals(wall("2011-02-21T17:00:00"), task.getEnd());
		assertEquals(wall("2011-02-21T17:00:00"), task.getEarlyFinish());
		assertEquals(wall("2011-02-22T08:00:00"), successor.getStart());
		assertEquals(wall("2011-02-07T08:00:00"), assignment.getStart());
		assertEquals(wall("2011-02-21T17:00:00"), assignment.getEnd());
		assertEquals(288_000_000L, task.getDurationMillis());
		assertEquals(198_000_000L, assignment.getWork(null));
		assertEquals(0L, assignment.getActualWork(null));
		assertEquals(198_000_000L, assignment.getRemainingWork());
		org.junit.jupiter.api.Assertions.assertTrue(assignment.hasImportedTimephasedWork());

		// The linked product history is tested independently of whole-document
		// binary MPP verification; movesImportedContourPastGap above is the
		// real binary writer + independent reader control for this same source.
		var original = new MPPReader().read(source.toFile()).getTaskByUniqueID(17).getResourceAssignments().getFirst();
		var saved = Mpp14Export.snapshot(project).getTaskByUniqueID(17).getResourceAssignments().getFirst();
		assertEquals(LocalDateTime.of(2011, 2, 7, 8, 0), saved.getTask().getStart());
		assertEquals(LocalDateTime.of(2011, 2, 21, 17, 0), saved.getTask().getFinish());
		assertEquals(original.getRawTimephasedRemainingRegularWork().stream()
			.map(row -> row.getTotalAmount().getDuration()).filter(value -> value > 0).toList(),
			saved.getRawTimephasedRemainingRegularWork().stream()
				.map(row -> row.getTotalAmount().getDuration()).filter(value -> value > 0).toList());
		assertEquals(2, saved.getTask().getWorkSplits().size());

		org.junit.jupiter.api.Assertions.assertTrue(schedules.split(this, task,
			wall("2011-02-14T08:00:00"), wall("2011-02-15T08:00:00"), undo.getEditSupport()));
		assertEquals(wall("2011-02-22T17:00:00"), task.getEnd());
		assertEquals(wall("2011-02-23T08:00:00"), successor.getStart());
		undo.undo();
		assertEquals(wall("2011-02-21T17:00:00"), task.getEnd());
		assertEquals(wall("2011-02-22T08:00:00"), successor.getStart());
		undo.undo();
		assertEquals(wall("2011-02-18T17:00:00"), task.getEnd());
		assertEquals(wall("2011-02-21T08:00:00"), successor.getStart());
		undo.redo();
		assertEquals(wall("2011-02-21T17:00:00"), task.getEnd());
		assertEquals(wall("2011-02-22T08:00:00"), successor.getStart());
		undo.redo();
		assertEquals(wall("2011-02-22T17:00:00"), task.getEnd());
		assertEquals(wall("2011-02-23T08:00:00"), successor.getStart());
		var restored = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		assertEquals(198_000_000L, restored.getWork(null));
		assertEquals(0L, restored.getActualWork(null));
		assertEquals(198_000_000L, restored.getRemainingWork());
		org.junit.jupiter.api.Assertions.assertTrue(restored.hasImportedTimephasedWork());
	}

	private static long wall(String date) {
		return com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(LocalDateTime.parse(date));
	}

	/** The generated file of a split contoured assignment reopens as it was saved, twice over (#3338). */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(doubles = { 0D, 0.25D })
	void reopenedContouredSplitKeepsDurationWorkContourAndRows(double progress) throws Exception {
		var path = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var model = new MspImporter().importProject(path.toString(), (v, l) -> {});
		var task = (com.microproject.model.task.NormalTask) model.findByUniqueId(17);
		task.split(this, wall("2011-02-08T08:00:00"), wall("2011-02-09T08:00:00"));
		if (progress > 0D) {
			task.setPercentComplete(progress);
			model.recalculate();
		}
		var expected = state(model);
		if (progress == 0D)
			assertEquals(java.util.List.of(wall("2011-02-07T08:00:00"), wall("2011-02-21T17:00:00"), 288_000_000L,
				wall("2011-02-21T17:00:00"), 198_000_000L, 0L, 198_000_000L,
				(long) com.microproject.model.assignment.contour.ContourTypes.Kind.CONTOURED.code()),
				expected.subList(0, 8));
		var rows = rows(model);
		if (progress == 0D)
			assertEquals(java.util.List.of(60, 120, 180, 240, 300, 360, 420, 480, 540, 600), rows);
		for (int generation = 0; generation < 2; generation++) {
			var out = new java.io.ByteArrayOutputStream();
			new Mpp14Writer().write(Mpp14Export.snapshot(model), out);
			model = new MspImporter().importProject(new java.io.ByteArrayInputStream(out.toByteArray()), "mpp",
				(v, l) -> {});
			assertEquals(expected, state(model), "generation " + generation);
			assertEquals(rows, rows(model), "generation " + generation);
		}
	}

	/** Dates, duration, work, contour and split of task 17. */
	private static java.util.List<Object> state(com.microproject.model.task.Project project) {
		var task = (com.microproject.model.task.NormalTask) project.findByUniqueId(17);
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().getFirst();
		return java.util.List.of(task.getStart(), task.getEnd(), task.getDurationMillis(), assignment.getEnd(),
			assignment.getWork(null), assignment.getActualWork(null), assignment.getRemainingWork(),
			(long) assignment.getWorkContourType(), task.getTaskSplitIntervals());
	}

	/** The remaining work periods an independent reader finds in a new file of the project. */
	private static java.util.List<Integer> rows(com.microproject.model.task.Project project) throws Exception {
		var out = new java.io.ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(project), out);
		return new MPPReader().read(new java.io.ByteArrayInputStream(out.toByteArray())).getTaskByUniqueID(17)
			.getResourceAssignments().getFirst().getRawTimephasedRemainingRegularWork().stream()
			.map(p -> (int) p.getTotalAmount().getDuration()).filter(n -> n > 0).toList();
	}

	@Test
	void startedTaskRetainsActualWorkWhenSplit() throws Exception {
		Path path = Path.of("testdata/mpxj/project2019/assignment-assignments-project2019-mpp14.mpp");
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (v, l) -> {});
		var task = (com.microproject.model.task.NormalTask) model.findByUniqueId(2);
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		long actual = assignment.getActualWork(null);
		long remaining = assignment.getRemainingWork();
		org.junit.jupiter.api.Assertions.assertTrue(actual > 0);
		long day = 86400000L;
		task.split(this, assignment.getStop() + day, assignment.getStop() + 2 * day);
		var out = new java.io.ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(model), out);
		var saved = new MPPReader().read(new java.io.ByteArrayInputStream(out.toByteArray()))
			.getTaskByUniqueID(2).getResourceAssignments().getFirst();
		org.junit.jupiter.api.Assertions.assertTrue(saved.getTask().getWorkSplits().size() >= 2);
		assertEquals(actual / 3600000d, saved.getActualWork().convertUnits(org.mpxj.TimeUnit.HOURS,
			saved.getParentFile().getProjectProperties()).getDuration(), 0.001);
		assertEquals(remaining / 3600000d, saved.getRemainingWork().convertUnits(org.mpxj.TimeUnit.HOURS,
			saved.getParentFile().getProjectProperties()).getDuration(), 0.001);
	}
	@Test
	void manualSplitSurvivesSaveAndSecondGeneration() throws Exception {
		Path path = Path.of("testdata/mpxj/project2019/assignment-assignments-project2019-mpp14.mpp");
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (v, l) -> {});
		var task = (com.microproject.model.task.NormalTask) model.findByUniqueId(1);
		long day = 86400000L;
		task.split(this, task.getStart() + day, task.getStart() + 2 * day);
		assertEquals(1, task.getTaskSplitIntervals().size());
		for (int i = 0; i < 2; i++) {
			var out = new java.io.ByteArrayOutputStream();
			new Mpp14Writer().write(Mpp14Export.snapshot(model), out);
			var read = new MPPReader().read(new java.io.ByteArrayInputStream(out.toByteArray()));
			var saved = read.getTaskByUniqueID(1);
			assertEquals(2, saved.getWorkSplits().size(), saved.getWorkSplits().toString());
			assertEquals(LocalDateTime.of(2016, 1, 4, 17, 0), saved.getWorkSplits().getFirst().getEnd());
			assertEquals(LocalDateTime.of(2016, 1, 6, 8, 0), saved.getWorkSplits().getLast().getStart());
			assertEquals(80.0, saved.getWork().getDuration(), 0.001);
			model = new MspImporter().importProject(new java.io.ByteArrayInputStream(out.toByteArray()), "mpp", (v, l) -> {});
		}
	}

	@Test
	void preservesContinuousWorkRangeFinishOnMppExport(@TempDir Path directory) throws Exception {
		Path source = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var raw = new MPPReader().read(source.toFile()).getTaskByUniqueID(8);
		assertEquals(LocalDateTime.of(2011, 2, 18, 17, 0), raw.getFinish());
		var project = new MspImporter().importProject(source.toString(), (v, l) -> {});
		project.findByUniqueId(8).setName("Edited");
		Path output = directory.resolve("copy.mpp");
		new Mpp14Writer().write(Mpp14Export.snapshot(project), output.toFile());
		var result = new MPPReader().read(output.toFile());
		var saved = result.getTaskByUniqueID(8);
		var original = new MPPReader().read(source.toFile());
		for (int uid : new int[] {4, 5, 10, 11, 12, 13, 14, 17}) {
			var a = original.getTaskByUniqueID(uid).getResourceAssignments().getFirst();
			var b = result.getTaskByUniqueID(uid).getResourceAssignments().getFirst();
			assertEquals(a.getResume(), b.getResume(), "resume " + uid);
			Mpp14CorpusTest.comparePeriods(a.getRawTimephasedActualRegularWork(), b.getRawTimephasedActualRegularWork());
			Mpp14CorpusTest.comparePeriods(a.getRawTimephasedRemainingRegularWork(), b.getRawTimephasedRemainingRegularWork());
		}
		assertEquals("Edited", saved.getName());
		assertEquals(raw.getStart(), saved.getStart());
		assertEquals(raw.getFinish(), saved.getFinish());
		var task = project.findByUniqueId(8);
		var changedFinish = raw.getFinish().plusDays(1);
		task.setEnd(com.microproject.exchange.mpx.converter.MpxDates.toModelWallTime(changedFinish));
		assertEquals(changedFinish, Mpp14Export.snapshot(project).getTaskByUniqueID(8).getFinish());
	}
}
