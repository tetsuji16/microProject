/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;

class Mpp14TimephasedTest {
	@Test
	void roundTripsSplitRemainingWork() throws Exception {
		var assignment = assignment();
		assignment.getTask().setDuration(Duration.getInstance(2, TimeUnit.DAYS));
		assignment.setWork(Duration.getInstance(8, TimeUnit.HOURS));
		assignment.setRemainingWork(Duration.getInstance(8, TimeUnit.HOURS));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var output = new java.io.ByteArrayOutputStream();
		new Mpp14Writer().write(assignment.getParentFile(), output);
		var read = new org.mpxj.mpp.MPPReader().read(new java.io.ByteArrayInputStream(output.toByteArray()));
		var periods = read.getResourceAssignments().getFirst().getRawTimephasedRemainingRegularWork();
		assertEquals(3, periods.size());
		assertEquals(0, periods.get(1).getTotalAmount().getDuration(), 0.001);
		assertEquals(LocalDateTime.parse("2025-01-07T08:00"), periods.get(2).getStart());
	}
	@Test
	void encodesActualWorkPeriods() throws Exception {
		var assignment = assignment();
		assignment.getRawTimephasedActualRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedActualRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var data = java.nio.ByteBuffer.wrap(Mpp14Timephased.actual(assignment)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		assertEquals(3, data.getShort(0));
		assertEquals(240000.0, data.getDouble(36));
		assertEquals(240000.0, data.getDouble(56));
		assertEquals(480000.0, data.getDouble(76));
	}
	@Test
	void rejectsOverlappingWork() throws Exception {
		var assignment = assignment();
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T11:00", "2025-01-06T17:00", 5));
		assertThrows(java.io.IOException.class, () -> Mpp14Timephased.remaining(assignment));
	}
	@Test
	void preservesGapAsZeroWorkBlock() throws Exception {
		var assignment = assignment();
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var bytes = java.nio.ByteBuffer.wrap(Mpp14Timephased.remaining(assignment)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		assertEquals(3, bytes.getShort(0));
		assertEquals(bytes.getDouble(44), bytes.getDouble(72));
		assertEquals(480000.0, bytes.getDouble(100), 0.001);
	}

	private static org.mpxj.ResourceAssignment assignment() {
		var project = new ProjectFile();
		project.setDefaultCalendar(project.addDefaultBaseCalendar());
		var task = project.addTask();
		task.setName("Split");
		task.setStart(LocalDateTime.parse("2025-01-06T08:00"));
		task.setFinish(LocalDateTime.parse("2025-01-07T17:00"));
		var resource = project.addResource();
		resource.setName("Operator");
		var assignment = task.addResourceAssignment(resource);
		assignment.setUnits(100);
		assignment.setStart(task.getStart());
		assignment.setFinish(task.getFinish());
		assignment.setResume(task.getStart());
		return assignment;
	}

	private static TimephasedWork item(String start, String finish, double hours) {
		var item = new TimephasedWork();
		item.setStart(LocalDateTime.parse(start));
		item.setFinish(LocalDateTime.parse(finish));
		item.setTotalAmount(Duration.getInstance(hours, TimeUnit.HOURS));
		return item;
	}
}
