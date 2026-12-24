/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static com.microproject.exchange.mpp.Mpp14Binary.buffer;
import static com.microproject.exchange.mpp.Mpp14Binary.timestamp;

import java.io.ByteArrayOutputStream;
import java.nio.ByteOrder;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

import org.mpxj.ProjectFile;
import org.mpxj.ScheduleFrom;
import org.mpxj.TimeUnit;

/** MPP14 length-prefixed properties. Property IDs belong to the on-disk format. */
final class Mpp14Properties {
	private final ByteArrayOutputStream records = new ByteArrayOutputStream();
	private int count;

	static void encode(ProjectFile project, Map<String, byte[]> streams) {
		var p = project.getProjectProperties();
		var root = new Mpp14Properties();
		root.string(893386760, p.getName());
		root.small(893386767, p.getAutoFilter() ? 1 : 0);
		streams.put("Props14", root.bytes());
		var view = new Mpp14Properties();
		byte[] fonts = Mpp14SourceData.fonts(project);
		if (fonts != null) view.add(54525952, 0, fonts);
		view.small(54525961, p.getShowProjectSummaryTask() ? 1 : 0);
		streams.put("   214/Props", view.bytes());
		var data = new Mpp14Properties();
		if (!project.getResourceAssignments().isEmpty()) data.add(131095, 0, Mpp14AssignmentMap.encode());
		data.integer(37748738, timestamp(p.getStartDate()));
		data.integer(37748739, timestamp(p.getFinishDate()));
		data.integer(37748805, timestamp(p.getStatusDate()));
		data.small(37748740, p.getScheduleFrom() == ScheduleFrom.FINISH ? 0 : 1);
		if (project.getDefaultCalendar() != null) {
			data.string(37748750, project.getDefaultCalendar().getName());
		}
		data.string(37748752, p.getCurrencySymbol());
		data.string(37753787, p.getCurrencyCode());
		data.small(37748754, p.getCurrencyDigits() == null ? 2 : p.getCurrencyDigits());
		data.small(37748757, durationUnits(p.getDefaultDurationUnits()));
		data.small(37748758, p.getDefaultWorkUnits() == null ? 2 : 1 + p.getDefaultWorkUnits().getValue());
		data.small(37748761, p.getUpdatingTaskStatusUpdatesResourceStatus() ? 1 : 0);
		data.small(37748762, p.getSplitInProgressTasks() ? 1 : 0);
		data.small(37748764, time(p.getDefaultStartTime(), 8));
		data.small(37748769, time(p.getDefaultEndTime(), 17));
		data.integer(37748765, p.getMinutesPerDay());
		data.integer(37748766, p.getMinutesPerWeek());
		data.small(37753743, p.getDaysPerMonth());
		data.small(37748773, p.getWeekStartDay() == null ? 0 : p.getWeekStartDay().getValue() % 7);
		if (p.getFiscalYearStartMonth() != null) data.small(37748780, p.getFiscalYearStartMonth());
		data.small(37748793, p.getMultipleCriticalPaths() ? 1 : 0);
		data.small(37748794, p.getHonorConstraints() ? 0 : 1);
		data.small(37753800, p.getNewTasksAreManual() ? 1 : 0);
		data.integer(37753749, timestamp(p.getBaselineDate()));
		for (int i = 1; i <= 10; i++) {
			data.integer(37753749 + i, timestamp(p.getBaselineDate(i)));
		}
		UUID guid = p.getGUID();
		if (guid != null) {
			long msb = guid.getMostSignificantBits();
			data.add(37748777, 0, buffer(16).putInt((int) (msb >>> 32)).putShort((short) (msb >>> 16))
				.putShort((short) msb).order(ByteOrder.BIG_ENDIAN).putLong(guid.getLeastSignificantBits()).array());
		}
		streams.put("   114/Props", data.bytes());
	}

	private static int time(LocalTime value, int fallbackHour) {
		return value == null ? fallbackHour * 600 : value.toSecondOfDay() / 6;
	}

	static int durationUnits(TimeUnit units) {
		return switch (units) {
			case MINUTES -> 3;
			case ELAPSED_MINUTES -> 4;
			case HOURS -> 5;
			case ELAPSED_HOURS -> 6;
			case ELAPSED_DAYS -> 8;
			case WEEKS -> 9;
			case ELAPSED_WEEKS -> 10;
			case MONTHS -> 11;
			case ELAPSED_MONTHS -> 12;
			case null, default -> 7;
		};
	}

	private void small(int key, int value) {
		add(key, 2, buffer(2).putShort((short) value).array());
	}

	private void integer(int key, int value) {
		add(key, 4, buffer(4).putInt(value).array());
	}

	private void string(int key, String value) {
		if (value != null) {
			add(key, 0, Mpp14Binary.text(value));
		}
	}

	private void add(int key, int type, byte[] value) {
		records.writeBytes(buffer(12).putInt(value.length).putInt(key).putInt(type).array());
		records.writeBytes(value);
		if ((value.length & 1) != 0) {
			records.write(0);
		}
		count++;
	}

	private byte[] bytes() {
		int size = 16 + records.size();
		return buffer(size).putInt(size - 4).putInt(size - 4).putInt(0x16d08)
			.putShort((short) count).putShort((short) 0x8a).put(records.toByteArray()).array();
	}
}
