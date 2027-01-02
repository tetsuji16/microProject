/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.Task;
import org.mpxj.TimeUnit;
import org.mpxj.TaskMode;

/** Encodes the MPP14 task table using the standard field layout. */
final class Mpp14Tasks {
	private static final String PREFIX = "   114/TBkndTask/";
	private static final int[] TEXT_FIELDS = { 51, 54, 57, 60, 63, 66, 67, 68, 69, 70 };
	private static final int[] BASELINE_COST = { 6, 484, 495, 506, 517, 528, 546, 557, 568, 579, 590 };
	private static final int ROW_SIZE = 206;
	private static final int SECONDARY_SIZE = 92;

	private Mpp14Tasks() {
	}

	static void encode(ProjectFile project, Map<String, byte[]> streams) throws IOException {
		List<Task> tasks = project.getTasks();
		int count = tasks.size() + 3;
		ByteBuffer fixed = Mpp14Binary.buffer(Math.multiplyExact(count, ROW_SIZE));
		ByteBuffer secondary = Mpp14Binary.buffer(Math.multiplyExact(count, SECONDARY_SIZE));
		Mpp14Variables variable = new Mpp14Variables();
		byte[] fixedMeta = Mpp14Binary.fixedMeta(47, count, ROW_SIZE);
		byte[] secondaryMeta = Mpp14Binary.fixedMeta(92, count, SECONDARY_SIZE);
		for (int index = 0; index < count; index++) {
			int start = index * ROW_SIZE;
			int second = index * SECONDARY_SIZE;
			if (index < 3) {
				fixed.putInt(start, -1);
				continue;
			}
			Task task = tasks.get(index - 3);
			Integer uid = task.getUniqueID();
			if (uid == null || uid < 0) {
				throw new IOException("Task requires a nonnegative unique ID");
			}
			int meta = 16 + index * 47;
			int meta2 = 16 + index * 92;
			if (task.getMilestone()) {
				fixedMeta[meta + 10] |= 0x02;
			}
			for (int flag = 1; flag <= 20; flag++) {
				if (task.getFlag(flag)) {
					int offset = flag <= 10 ? 24 : 33;
					int mask = 1 << (flag <= 10 ? flag : flag - 10);
					fixedMeta[meta + offset + 1] |= (byte) (mask >> 8);
					fixedMeta[meta + offset] |= (byte) mask;
				}
			}
			if (task.getMarked()) {
				fixedMeta[meta + 12] |= 0x02;
			}
			if (task.getRollup()) {
				fixedMeta[meta + 12] |= 0x04;
			}
			if (task.getHideBar()) {
				fixedMeta[meta + 12] |= (byte) 0x80;
			}
			if (task.getEffortDriven()) {
				fixedMeta[meta + 13] |= 0x08;
			}
			if (task.getLevelAssignments()) {
				fixedMeta[meta + 16] |= 0x04;
			}
			if (task.getLevelingCanSplit()) {
				fixedMeta[meta + 16] |= 0x02;
			}
			if (task.getIgnoreResourceCalendar()) {
				fixedMeta[meta + 17] |= 0x20;
			}
			if (task.getActive()) {
				secondaryMeta[meta2 + 8] |= 0x40;
			}
			if (task.getTaskMode() == TaskMode.MANUALLY_SCHEDULED) {
				secondaryMeta[meta2 + 8] |= (byte) 0x80;
			}
			// Project sorts rows by this secondary key when reconstructing the outline.
			secondary.putLong(second + 16, number(task.getID()));
			fixed.putInt(start, uid);
			fixed.putInt(start + 4, number(task.getID()));
			fixed.putInt(start + 16, optionalTimestamp(task.getStop()));
			fixed.putInt(start + 20, optionalTimestamp(task.getResume() == null ? task.getStart() : task.getResume()));
			fixed.putInt(start + 36, task.getParentTaskUniqueID() == null ? -1 : task.getParentTaskUniqueID());
			fixed.putShort(start + 40, (short) number(task.getOutlineLevel()));
			Duration duration = task.getDuration();
			TimeUnit units = duration == null ? TimeUnit.DAYS : duration.getUnits();
			fixed.putInt(start + 42, tenths(duration, project));
			fixed.putShort(start + 46, (short) Mpp14Properties.durationUnits(units));
			fixed.putInt(start + 48, tenths(task.getActualDuration(), project));
			fixed.putInt(start + 52, tenths(task.getRemainingDuration(), project));
			fixed.putShort(start + 56, (short) (task.getConstraintType() == null ? 0 : task.getConstraintType().getValue()));
			fixed.putInt(start + 64, Mpp14Binary.timestamp(task.getScheduledStart() == null ? task.getStart() : task.getScheduledStart()));
			fixed.putInt(start + 68, Mpp14Binary.timestamp(task.getScheduledFinish() == null ? task.getFinish() : task.getScheduledFinish()));
			fixed.putInt(start + 72, Mpp14Binary.timestamp(task.getActualStart()));
			fixed.putInt(start + 76, Mpp14Binary.timestamp(task.getActualFinish()));
			fixed.putInt(start + 80, optionalTimestamp(task.getConstraintDate()));
			fixed.putShort(start + 88, (short) (task.getPriority() == null ? 500 : task.getPriority().getValue()));
			fixed.putShort(start + 90, (short) number(task.getPercentageComplete()));
			fixed.putShort(start + 92, (short) number(task.getPercentageWorkComplete()));
			fixed.putShort(start + 94, (short) (task.getType() == null ? 0 : task.getType().ordinal()));
			if (task.getCreateDate() != null) fixed.putInt(start + 98, optionalTimestamp(task.getCreateDate()));
			fixed.putShort(start + 96, (short) (task.getFixedCostAccrual() == null ? 0 : task.getFixedCostAccrual().getValue()));
			fixed.putInt(start + 118, task.getCalendarUniqueID() == null ? -1 : task.getCalendarUniqueID());
			fixed.putInt(start + 122, optionalTimestamp(task.getDeadline()));
			fixed.putDouble(start + 126, work(task.getWork(), project));
			fixed.putDouble(start + 134, work(task.getActualWork(), project));
			fixed.putDouble(start + 142, work(task.getRemainingWork(), project));
			fixed.putDouble(start + 150, currency(task.getCost()));
			fixed.putDouble(start + 158, currency(task.getFixedCost()));
			fixed.putDouble(start + 166, currency(task.getActualCost()));
			fixed.putDouble(start + 174, currency(task.getRemainingCost()));
			secondary.putInt(second + 50, Mpp14Binary.timestamp(task.getStart()));
			secondary.putInt(second + 54, Mpp14Binary.timestamp(task.getFinish()));
			if (task.getManualDuration() != null) {
				secondary.putInt(second + 58, tenths(task.getManualDuration(), project));
				secondary.putShort(second + 62, (short) Mpp14Properties.durationUnits(task.getManualDuration().getUnits()));
			}
			variable.text(uid, 14, task.getName());
			variable.text(uid, 16, task.getWBS());
			// Dedicated manual-entry fields, NOT generic Text1..30. Field IDs were
			// measured in Project 2019's task-textvalues MPP14 fixture.
			variable.text(uid, 1285, task.getStartText());
			variable.text(uid, 1286, task.getFinishText());
			variable.text(uid, 1287, task.getDurationText());
			for (int field = 1; field <= 30; field++) {
				variable.text(uid, field <= 10 ? TEXT_FIELDS[field - 1] : 306 + field, task.getText(field));
			}
			for (int field = 1; field <= 20; field++) {
				Number value = task.getNumber(field);
				if (value != null) {
					variable.number(uid, field <= 5 ? 86 + field : 296 + field, value.doubleValue());
				}
			}
			for (int field = 1; field <= 10; field++) {
				variable.date(uid, 264 + field, task.getDate(field));
				int startField = field <= 5 ? 49 + field * 3 : 270 + field * 2;
				variable.date(uid, startField, task.getStart(field));
				variable.date(uid, startField + 1, task.getFinish(field));
				Duration custom = task.getDuration(field);
				if (custom != null) {
					variable.integer(uid, field <= 3 ? 102 + field : 271 + field, tenths(custom, project));
					variable.add(uid, field <= 3 ? 182 + field : 333 + field,
						Mpp14Binary.buffer(2).putShort((short) Mpp14Properties.durationUnits(custom.getUnits())).array());
				}
				if (task.getCost(field) != null) {
					variable.number(uid, field <= 3 ? 105 + field : 254 + field, currency(task.getCost(field)));
				}
			}
			for (int slot = 0; slot <= 10; slot++) {
				int dateField = 1299 + 3 * slot;
				int costField = BASELINE_COST[slot];
				variable.date(uid, dateField, slot == 0 ? task.getBaselineStart() : task.getBaselineStart(slot));
				variable.date(uid, dateField + 1, slot == 0 ? task.getBaselineFinish() : task.getBaselineFinish(slot));
				Duration span = slot == 0 ? task.getBaselineDuration() : task.getBaselineDuration(slot);
				if (span != null) {
					variable.integer(uid, dateField + 2, tenths(span, project));
					variable.add(uid, slot == 0 ? 179 : costField + 4,
						Mpp14Binary.buffer(2).putShort((short) Mpp14Properties.durationUnits(span.getUnits())).array());
				}
				Duration baselineWork = slot == 0 ? task.getBaselineWork() : task.getBaselineWork(slot);
				if (baselineWork != null) {
					variable.number(uid, slot == 0 ? 1 : costField + 1, work(baselineWork, project));
				}
				Number cost = slot == 0 ? task.getBaselineCost() : task.getBaselineCost(slot);
				if (cost != null) {
					variable.number(uid, costField, currency(cost));
				}
			}
		}
		streams.put(PREFIX + "FixedData", fixed.array());
		streams.put(PREFIX + "FixedMeta", fixedMeta);
		streams.put(PREFIX + "Fixed2Data", secondary.array());
		streams.put(PREFIX + "Fixed2Meta", secondaryMeta);
		variable.write(streams, PREFIX);
	}

	// MPXConverter maps the model's missing constraint and deadline (0L) to the Unix epoch.
	private static int optionalTimestamp(java.time.LocalDateTime value) {
		return java.time.LocalDateTime.of(1970, 1, 1, 0, 0).equals(value) ? -1 : Mpp14Binary.timestamp(value);
	}

	private static int number(Number value) {
		return value == null ? 0 : value.intValue();
	}

	private static int tenths(Duration value, ProjectFile project) {
		if (value == null) {
			return -1;
		}
		double minutes = value.convertUnits(TimeUnit.MINUTES, project.getProjectProperties()).getDuration();
		return Math.toIntExact(Math.round(Mpp14Binary.finite(minutes * 10)));
	}

	private static double work(Duration value, ProjectFile project) {
		return value == null ? 0 : Mpp14Binary.finite(value.convertUnits(TimeUnit.MINUTES, project.getProjectProperties()).getDuration() * 1000);
	}

	private static double currency(Number value) {
		return value == null ? 0 : Mpp14Binary.finite(value.doubleValue() * 100);
	}

}
