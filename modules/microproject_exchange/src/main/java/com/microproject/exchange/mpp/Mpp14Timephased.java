/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.mpxj.ProjectCalendar;
import org.mpxj.ResourceAssignment;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;
import org.mpxj.WorkContour;

/** Encode cumulative regular work and working-time gaps using separate actual and remaining records. */
final class Mpp14Timephased {
	private record Block(double cumulativeWork, int elapsed) {}

	// The MPP remaining-work header stores a contour code in an unsigned LE short
	// at byte 28. MPXJ 16.12.2 reads it there even when no remaining intervals exist.
	private static final int CONTOUR_OFFSET = 28;
	private static final List<WorkContour> MPP_CONTOURS = List.of(WorkContour.FLAT, WorkContour.BACK_LOADED,
		WorkContour.FRONT_LOADED, WorkContour.DOUBLE_PEAK, WorkContour.EARLY_PEAK, WorkContour.LATE_PEAK,
		WorkContour.BELL, WorkContour.TURTLE, WorkContour.CONTOURED);

	private Mpp14Timephased() {
	}

	static byte[] remaining(ResourceAssignment assignment) throws IOException {
		var work = assignment.getRawTimephasedRemainingRegularWork();
		int code = contourCode(assignment);
		if (work.isEmpty()) {
			// Preserve the selected name without fabricating a timephased distribution.
			// A zero-count, zero-amount header carries no work.
			if (code == 0) return null;
			return Mpp14Binary.buffer(44).putShort(CONTOUR_OFFSET, (short) code).array();
		}
		LocalDateTime start = assignment.getResume() == null ? assignment.getStart() : assignment.getResume();
		var blocks = blocks(assignment, work, start);
		var data = Mpp14Binary.buffer(Math.addExact(44, Math.multiplyExact(28, blocks.size())));
		data.putShort(0, (short) blocks.size());
		data.putDouble(16, blocks.getLast().cumulativeWork());
		data.putShort(CONTOUR_OFFSET, (short) code);
		data.position(44);
		for (Block block : blocks) {
			data.putDouble(block.cumulativeWork()).putDouble(0).putDouble(0).putInt(block.elapsed());
		}
		return data.array();
	}

	static int contourCode(ResourceAssignment assignment) throws IOException {
		WorkContour contour = assignment.getWorkContour();
		int code = contour == null ? 0 : MPP_CONTOURS.indexOf(contour);
		if (code < 0) throw new IOException("Unsupported MPP14 work contour for assignment " + assignment.getUniqueID());
		return code;
	}

	private static List<Block> blocks(ResourceAssignment assignment, List<TimephasedWork> work, LocalDateTime start)
			throws IOException {
		ProjectCalendar calendar = assignment.getEffectiveCalendar();
		if (calendar == null || start == null || assignment.getFinish() == null)
			throw new IOException("Timephased work requires an assignment calendar and dates");
		List<Block> blocks = new ArrayList<>();
		LocalDateTime cursor = start;
		double cumulative = 0;
		for (TimephasedWork item : work) {
			if (item.getStart() == null || item.getFinish() == null || item.getTotalAmount() == null
					|| item.getStart().isBefore(cursor) || !item.getFinish().isAfter(item.getStart())
					|| item.getFinish().isAfter(assignment.getFinish()))
				throw new IOException("Invalid or overlapping timephased work");
			double gap = minutes(calendar, cursor, item.getStart());
			if (gap > 0) blocks.add(new Block(Mpp14Binary.finite(cumulative * 1000), elapsed(calendar, start, item.getStart())));
			double amount = item.getTotalAmount().convertUnits(TimeUnit.MINUTES,
				assignment.getParentFile().getProjectProperties()).getDuration();
			if (!Double.isFinite(amount) || amount < 0 || minutes(calendar, item.getStart(), item.getFinish()) <= 0)
				throw new IOException("Invalid timephased work amount");
			cumulative = Mpp14Binary.finite(cumulative + amount);
			blocks.add(new Block(Mpp14Binary.finite(cumulative * 1000), elapsed(calendar, start, item.getFinish())));
			cursor = item.getFinish();
		}
		if (blocks.size() > Short.MAX_VALUE) throw new IOException("Too many timephased work blocks");
		return blocks;
	}

	/** Encode completed regular work using the 20-byte MPP14 records. */
	static byte[] actual(ResourceAssignment assignment) throws IOException {
		return actual(assignment, assignment.getRawTimephasedActualRegularWork());
	}

	static byte[] actual(ResourceAssignment assignment, List<TimephasedWork> work) throws IOException {
		if (work.isEmpty()) return null;
		var blocks = blocks(assignment, work, assignment.getStart());
		var data = Mpp14Binary.buffer(Math.addExact(36, Math.multiplyExact(20, blocks.size())));
		data.putShort(0, (short) blocks.size());
		data.putDouble(16, blocks.getLast().cumulativeWork());
		data.putInt(24, blocks.getLast().elapsed());
		data.position(36);
		double previousWork = 0;
		int previousElapsed = 0;
		for (var block : blocks) {
			double rate = (block.cumulativeWork() - previousWork) / (block.elapsed() - previousElapsed) * 800;
			if (!Double.isFinite(rate)) throw new IOException("Actual work period below MPP14 precision");
			data.putDouble(block.cumulativeWork()).putDouble(rate).putInt(block.elapsed());
			previousWork = block.cumulativeWork();
			previousElapsed = block.elapsed();
		}
		return data.array();
	}
	private static double minutes(ProjectCalendar calendar, LocalDateTime start, LocalDateTime finish) {
		return calendar.getWork(start, finish, TimeUnit.MINUTES).getDuration();
	}

	private static int elapsed(ProjectCalendar calendar, LocalDateTime start, LocalDateTime finish) throws IOException {
		double value = minutes(calendar, start, finish) * 80;
		if (!Double.isFinite(value) || value < 0 || value > Integer.MAX_VALUE)
			throw new IOException("Timephased work exceeds MPP14 duration range");
		return (int) Math.round(value);
	}
}
