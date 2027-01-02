/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.mpxj.ConstraintType;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.Task;
import org.mpxj.TimeUnit;
import org.mpxj.mpp.MPPReader;

class Mpp14TasksTest {
	@Test
	void manualScheduleTextIsNotAUserTextColumnOrACalculatedDate() throws Exception {
		ProjectFile file = new ProjectFile();
		Task task = file.addTask();
		task.setName("Phase");
		task.setTaskMode(org.mpxj.TaskMode.MANUALLY_SCHEDULED);
		var start = LocalDateTime.of(2025, 3, 3, 8, 0);
		task.setStart(start);
		task.setFinish(start.plusHours(8));
		task.setStartText("  設計後  ");
		task.setFinishText("nach Freigabe");
		task.setDurationText("未定");
		task.setText(1, "ordinary custom column");
		Task other = file.addTask();
		other.setName("other");
		other.setStartText("");
		var bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(file, bytes);
		var output = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
		var actual = output.getTaskByUniqueID(task.getUniqueID());
		assertEquals("  設計後  ", actual.getStartText());
		assertEquals("nach Freigabe", actual.getFinishText());
		assertEquals("未定", actual.getDurationText());
		assertEquals("ordinary custom column", actual.getText(1));
		assertEquals(start, actual.getStart());
		assertEquals("", output.getTaskByUniqueID(other.getUniqueID()).getStartText());
		org.junit.jupiter.api.Assertions.assertNull(output.getTaskByUniqueID(other.getUniqueID()).getDurationText());
	}

	@Test
	void taskFieldsSurviveBinaryRoundTrip() throws Exception {
		ProjectFile project = new ProjectFile();
		Task parent = project.addTask();
		parent.setName("Phase");
		Task task = parent.addTask();
		task.setName("Design");
		LocalDateTime start = LocalDateTime.of(2025, 3, 3, 8, 0);
		LocalDateTime finish = LocalDateTime.of(2025, 3, 4, 17, 0);
		task.setStart(start);
		task.setFinish(finish);
		task.setDuration(Duration.getInstance(2, TimeUnit.DAYS));
		task.setWork(Duration.getInstance(16, TimeUnit.HOURS));
		task.setPercentageComplete(25);
		task.setConstraintType(ConstraintType.START_NO_EARLIER_THAN);
		task.setConstraintDate(start);
		task.setMilestone(false);
		task.setFlag(1, true);
		task.setText(1, "Review");
		task.setText(30, "設計");
		task.setNumber(20, 23.5);
		task.setDate(10, start);
		task.setCost(10, 123.5);
		task.setBaselineStart(10, start);
		task.setBaselineFinish(10, finish);
		task.setBaselineDuration(10, Duration.getInstance(2, TimeUnit.DAYS));
		task.setBaselineCost(10, 120);
		task.setBaselineWork(10, Duration.getInstance(16, TimeUnit.HOURS));
		task.setBaselineStart(start);
		task.setBaselineFinish(finish);
		task.setBaselineDuration(Duration.getInstance(2, TimeUnit.DAYS));
		task.setBaselineWork(Duration.getInstance(16, TimeUnit.HOURS));
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, output);
		ProjectFile result = new MPPReader().read(new ByteArrayInputStream(output.toByteArray()));
		Task actual = result.getTaskByUniqueID(task.getUniqueID());
		assertEquals("Design", actual.getName());
		assertEquals(parent.getUniqueID(), actual.getParentTaskUniqueID());
		assertEquals(start, actual.getStart());
		assertEquals(finish, actual.getFinish());
		assertEquals(2, actual.getDuration().getDuration(), 0.001);
		assertEquals(16, actual.getWork().convertUnits(TimeUnit.HOURS, result.getProjectProperties()).getDuration(), 0.001);
		assertEquals(25, actual.getPercentageComplete().intValue());
		assertEquals(ConstraintType.START_NO_EARLIER_THAN, actual.getConstraintType());
		assertEquals(start, actual.getConstraintDate());
		assertTrue(actual.getFlag(1));
		assertEquals("Review", actual.getText(1));
		assertEquals("設計", actual.getText(30));
		assertEquals(23.5, actual.getNumber(20).doubleValue(), 0.001);
		assertEquals(start, actual.getDate(10));
		assertEquals(123.5, actual.getCost(10).doubleValue(), 0.001);
		assertEquals(start, actual.getBaselineStart(10));
		assertEquals(finish, actual.getBaselineFinish(10));
		assertEquals(2, actual.getBaselineDuration(10).getDuration(), 0.001);
		assertEquals(120, actual.getBaselineCost(10).doubleValue(), 0.001);
		assertEquals(16, actual.getBaselineWork(10).getDuration(), 0.001);
		assertEquals(start, actual.getBaselineStart());
		assertEquals(finish, actual.getBaselineFinish());
		assertEquals(2, actual.getBaselineDuration().getDuration(), 0.001);
	}
}
