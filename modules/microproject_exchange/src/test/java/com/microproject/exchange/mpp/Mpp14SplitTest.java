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
