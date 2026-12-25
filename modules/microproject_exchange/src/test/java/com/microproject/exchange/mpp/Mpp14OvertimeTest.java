/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.mpxj.TimeUnit;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;

class Mpp14OvertimeTest {
	@Test
	void unequalActualOvertimeIntervalsSurviveRename() throws Exception {
		var path = Path.of("testdata/mpxj/project2019/assignment-assignments-project2019-mpp14.mpp");
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (v, label) -> {});
		var task = (NormalTask) model.findByUniqueId(2);
		((Assignment) task.getAssignments().iterator().next()).setOvertimeWork(8L * 3600000);
		var file = Mpp14Export.snapshot(model);
		var row = file.getTaskByUniqueID(2).getResourceAssignments().getFirst();
		var first = new org.mpxj.TimephasedWork(row.getRawTimephasedActualOvertimeWork().getFirst());
		var last = new org.mpxj.TimephasedWork(first);
		first.setFinish(first.getStart().withHour(17));
		last.setStart(first.getStart().plusDays(1));
		first.setTotalAmount(org.mpxj.Duration.getInstance(30, TimeUnit.MINUTES));
		last.setTotalAmount(org.mpxj.Duration.getInstance(90, TimeUnit.MINUTES));
		row.set(org.mpxj.AssignmentField.RAW_TIMEPHASED_ACTUAL_OVERTIME_WORK, java.util.List.of(first, last));
		var bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(file, bytes);
		var reopened = new MspImporter().importProject(new ByteArrayInputStream(bytes.toByteArray()), "mpp", (v, label) -> {});
		var edited = (NormalTask) reopened.findByUniqueId(2);
		edited.setName("Renamed");
		long stop = ((Assignment) edited.getAssignments().iterator().next()).getStop();
		edited.split(this, stop + 86400000L, stop + 2 * 86400000L);
		bytes.reset();
		new Mpp14Writer().write(Mpp14Export.snapshot(reopened), bytes);
		var saved = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals(java.util.List.of(30d, 90d), saved.getTaskByUniqueID(2).getResourceAssignments().getFirst()
			.getRawTimephasedActualOvertimeWork().stream().map(p -> p.getTotalAmount().getDuration()).toList());
	}

	@Test
	void editedOvertimeSurvivesTwoGenerationsWithActualAndRemainingIntervals() throws Exception {
		var path = Path.of("testdata/mpxj/project2019/assignment-assignments-project2019-mpp14.mpp");
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (v, label) -> {});
		for (int i = 0; i < 2; i++) {
			var task = (NormalTask) model.findByUniqueId(2);
			task.setName("Overtime " + i);
			var source = (Assignment) task.getAssignments().iterator().next();
			if (i == 0) {
				source.setOvertimeWork(8L * 3600000);
				long day = 86400000L;
				long stop = source.getStop();
				task.split(this, stop + day, stop + 2 * day);
				task.split(this, stop + 6 * day, stop + 7 * day);
				assertEquals(2, task.getTaskSplitIntervals().size());
			}
			assertEquals(8L * 3600000, source.getDetail().getOvertimeWork());
			assertEquals(88L * 3600000, source.getWork(null));
			var bytes = new ByteArrayOutputStream();
			new Mpp14Writer().write(Mpp14Export.snapshot(model), bytes);
			var result = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
			var saved = result.getTaskByUniqueID(2).getResourceAssignments().getFirst();
			var props = result.getProjectProperties();
			assertEquals(88, saved.getWork().convertUnits(TimeUnit.HOURS, props).getDuration(), 0.001);
			assertEquals(8, saved.getOvertimeWork().convertUnits(TimeUnit.HOURS, props).getDuration(), 0.001);
			assertEquals(2, saved.getActualOvertimeWork().convertUnits(TimeUnit.HOURS, props).getDuration(), 0.001);
			assertEquals(6, saved.getRemainingOvertimeWork().convertUnits(TimeUnit.HOURS, props).getDuration(), 0.001);
			assertEquals(120, saved.getRawTimephasedActualOvertimeWork().getFirst().getTotalAmount().getDuration(), 0.001);
			var periods = saved.getRawTimephasedRemainingOvertimeWork().stream()
				.filter(p -> p.getTotalAmount().getDuration() > 0).toList();
			assertEquals(3, periods.size());
			assertEquals(360, periods.stream().mapToDouble(p -> p.getTotalAmount().getDuration()).sum(), 0.001);
			model = new MspImporter().importProject(new ByteArrayInputStream(bytes.toByteArray()), "mpp", (v, label) -> {});
		}
	}
}
