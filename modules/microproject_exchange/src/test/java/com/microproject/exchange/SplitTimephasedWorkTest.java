/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import com.microproject.exchange.mpp.Mpp14Export;
import com.microproject.exchange.mpp.Mpp14Writer;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

/** The work of each day of a split task: none in the gap, and the delayed last day after it (#3366). */
class SplitTimephasedWorkTest {
	private static final long HOUR = 3_600_000L;

	@Test
	void flatWorkOfASplitMadeHere() throws Exception {
		assertWorkAvoidsGap(split(load(), 6), 6);
	}

	@Test
	void contouredWorkOfASplitMadeHere() throws Exception {
		assertWorkAvoidsGap(split(load(), 17), 17);
	}

	@Test
	void flatWorkOfAReopenedSplit() throws Exception {
		var out = new ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(split(load(), 6)), out);
		assertWorkAvoidsGap(new MspImporter().importProject(new ByteArrayInputStream(out.toByteArray()), "mpp",
			(v, l) -> {}), 6);
	}

	/** The split moves work, flat or contoured, without changing its total. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = { 6, 17 })
	void theSplitKeepsTheTotalWork(int uid) throws Exception {
		Project project = load();
		var assignment = (Assignment) ((NormalTask) project.findByUniqueId(uid)).getAssignments().getFirst();
		long work = assignment.getWork(null);
		long daily = workBetween(assignment, "2011-02-01", "2011-03-31");
		split(project, uid);
		assertEquals(work, assignment.getWork(null));
		assertEquals(daily, workBetween(assignment, "2011-02-01", "2011-03-31"), "sum over the days");
		assertEquals(daily, work, 1d);
	}

	/** Overtime follows the regular work around the gap (#3360). */
	@Test
	void overtimeStaysOutOfTheGap() throws Exception {
		Project project = load();
		var assignment = (Assignment) ((NormalTask) project.findByUniqueId(6)).getAssignments().getFirst();
		assignment.setOvertimeWork(8 * HOUR);
		project.recalculate();
		long work = assignment.getWork(null);
		split(project, 6);
		assertEquals(0L, workBetween(assignment, "2011-02-08", "2011-02-08"), "work on the interrupted day");
		assertEquals(work, assignment.getWork(null));
		assertEquals(work, workBetween(assignment, "2011-02-01", "2011-03-31"), 1d);
		assertEquals(8 * HOUR, assignment.getDetail().getOvertimeWork());
	}

	private static long workBetween(Assignment assignment, String first, String last) {
		return assignment.work(MpxDates.toModelWallTime(LocalDateTime.parse(first + "T00:00")),
			MpxDates.toModelWallTime(LocalDateTime.parse(last + "T00:00")) + 24 * HOUR);
	}

	private static Project load() throws Exception {
		return new MspImporter().importProject(
			Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath().toString(), (v, l) -> {});
	}

	private Project split(Project project, int uid) {
		var task = (NormalTask) project.findByUniqueId(uid);
		task.split(this, task.getStart() + 24 * HOUR, task.getStart() + 48 * HOUR);
		return project;
	}

	private static void assertWorkAvoidsGap(Project project, int uid) {
		var assignment = (Assignment) ((NormalTask) project.findByUniqueId(uid)).getAssignments().getFirst();
		assertEquals(0L, work(assignment, "2011-02-08"), "work on the interrupted day");
		org.junit.jupiter.api.Assertions.assertTrue(work(assignment, "2011-02-21") > 0L, "work on the delayed day");
	}

	private static long work(Assignment assignment, String day) {
		long from = MpxDates.toModelWallTime(LocalDateTime.parse(day + "T00:00"));
		return assignment.remainingWork(from, from + 24 * HOUR);
	}
}
