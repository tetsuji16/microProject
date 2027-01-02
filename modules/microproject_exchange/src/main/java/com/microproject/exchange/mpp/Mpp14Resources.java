/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.Rate;
import org.mpxj.Relation;
import org.mpxj.Resource;
import org.mpxj.ResourceAssignment;
import org.mpxj.ResourceType;
import org.mpxj.Task;
import org.mpxj.TimeUnit;

import com.microproject.model.resource.EnterpriseResource;

final class Mpp14Resources {
	private Mpp14Resources() {
	}

	static void encode(ProjectFile project, Mpp14ResourceIds resourceIds, Map<String, byte[]> streams) throws IOException {
		List<byte[]> resources = new ArrayList<>();
		Mpp14Variables names = new Mpp14Variables();
		for (Resource resource : project.getResources()) {
			if (Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(resource.getUniqueID())) {
				continue;
			}
			int uid = id(resourceIds.get(resource.getUniqueID()));
			ByteBuffer row = Mpp14Binary.buffer(188);
			row.putInt(0, uid);
			row.putInt(4, id(resource.getID()));
			row.putShort(8, (short) 2);
			row.putShort(10, (short) 2);
			row.putDouble(28, resource.getType() == ResourceType.MATERIAL && resource.getStandardRate() != null
				? Mpp14Binary.finite(resource.getStandardRate().getAmount()) : rate(resource.getStandardRate(), project));
			row.putDouble(36, rate(resource.getOvertimeRate(), project));
			row.putDouble(44, hundredths(resource.getMaxUnits()));
			row.putDouble(52, work(resource.getWork(), project));
			row.putDouble(60, work(resource.getActualWork(), project));
			row.putDouble(68, work(resource.getBaselineWork(), project));
			row.putDouble(76, work(resource.getOvertimeWork(), project));
			row.putDouble(84, hundredths(resource.getCostPerUse()));
			row.putDouble(92, work(resource.getRemainingWork(), project));
			row.putDouble(100, work(resource.getRegularWork(), project));
			row.putDouble(140, hundredths(resource.getCost()));
			resources.add(row.array());
			names.text(uid, 1, resource.getName());
			names.text(uid, 2, resource.getInitials());
			names.text(uid, 3, resource.getGroup());
			names.text(uid, 10, resource.getCode());
			names.text(uid, 35, resource.getEmailAddress());
			names.text(uid, 299, resource.getMaterialLabel());
			for (int i = 1; i <= 30; i++) {
				int key = i <= 2 ? 7 + i : i <= 5 ? 27 + i : i <= 10 ? 91 + i : 214 + i;
				names.text(uid, key, resource.getText(i));
			}
			for (int i = 1; i <= 20; i++) {
				Number value = resource.getNumber(i);
				if (value != null) {
					names.number(uid, i <= 5 ? 111 + i : 199 + i, value.doubleValue());
				}
			}
		}
		table(streams, "TBkndRsc", resources, 37, 188, 50, 50);
		int resourceIndex = 0;
		for (Resource resource : project.getResources()) {
			if (Integer.valueOf(EnterpriseResource.UNASSIGNED_ID).equals(resource.getUniqueID())) {
				continue;
			}
			if (resource.getType() == ResourceType.COST) {
				streams.get(path("TBkndRsc", "Fixed2Meta"))[16 + resourceIndex * 50 + 8] |= 0x10;
			} else if (resource.getType() != ResourceType.NON_LABOR && resource.getType() != ResourceType.MATERIAL) {
				streams.get(path("TBkndRsc", "FixedMeta"))[16 + resourceIndex * 37 + 12] |= 0x10;
			}
			byte[] meta = streams.get(path("TBkndRsc", "FixedMeta"));
			for (int i = 1; i <= 20; i++) {
				if (resource.getFlag(i)) {
					int bit = i <= 10 ? 6 + i % 10 : i - 4;
					setBit(meta, 16 + resourceIndex * 37 + (i <= 10 ? 19 : 24), bit);
				}
			}
			resourceIndex++;
		}
		names.write(streams, path("TBkndRsc", ""));

		Mpp14Variables details = new Mpp14Variables();
		List<byte[]> assignments = new ArrayList<>();
		for (ResourceAssignment assignment : project.getResourceAssignments()) {
			ByteBuffer row = Mpp14Binary.buffer(110);
			row.putInt(0, id(assignment.getUniqueID()));
			row.putInt(4, id(assignment.getTaskUniqueID()));
			row.putInt(8, assignment.getResourceUniqueID() == null || assignment.getResourceUniqueID() == EnterpriseResource.UNASSIGNED_ID
				? EnterpriseResource.UNASSIGNED_ID : id(resourceIds.get(assignment.getResourceUniqueID())));
			row.putInt(12, Mpp14Binary.timestamp(assignment.getStart()));
			row.putInt(16, Mpp14Binary.timestamp(assignment.getFinish()));
			row.putInt(20, Mpp14Binary.timestamp(assignment.getResume() == null ? assignment.getStart() : assignment.getResume()));
			row.putInt(24, Mpp14Binary.timestamp(assignment.getStop()));
			row.putDouble(46, hundredths(assignment.getUnits()));
			row.putDouble(54, work(assignment.getWork(), project));
			row.putDouble(62, work(assignment.getActualWork(), project));
			row.putDouble(70, work(assignment.getRegularWork(), project));
			row.putDouble(78, work(assignment.getRemainingWork(), project));
			row.putDouble(86, hundredths(assignment.getCost()));
			row.putDouble(94, hundredths(assignment.getActualCost()));
			row.putDouble(102, hundredths(assignment.getRemainingCost()));
			assignments.add(row.array());
			int uid = assignment.getUniqueID();
			if (assignment.getOvertimeWork() != null) details.number(uid, 9, work(assignment.getOvertimeWork(), project));
			if (assignment.getActualOvertimeWork() != null) details.number(uid, 13, work(assignment.getActualOvertimeWork(), project));
			if (assignment.getRemainingOvertimeWork() != null) details.number(uid, 14, work(assignment.getRemainingOvertimeWork(), project));
			if (assignment.getActualOvertimeCost() != null) details.number(uid, 30, hundredths(assignment.getActualOvertimeCost()));
			if (assignment.getRemainingOvertimeCost() != null) details.number(uid, 31, hundredths(assignment.getRemainingOvertimeCost()));
			byte[] overtime = Mpp14Timephased.actual(assignment, assignment.getRawTimephasedActualOvertimeWork());
			if (overtime != null) details.add(uid, 51, overtime);
			var raw = Mpp14SourceData.assignmentFields(assignment);
			if (raw.isEmpty()) {
				byte[] planned = Mpp14Timephased.remaining(assignment);
				if (planned != null) details.add(uid, 49, planned);
				byte[] actual = Mpp14Timephased.actual(assignment);
				if (actual != null) details.add(uid, 50, actual);
			} else {
				raw.forEach((field, bytes) -> details.add(uid, field, bytes));
			}
			for (int i = 1; i <= 30; i++) {
				details.text(uid, i <= 10 ? 87 + i : 207 + i, assignment.getText(i));
			}
			for (int slot = 0; slot <= 10; slot++) {
				int workField = slot == 0 ? 16 : 280 + 9 * slot;
				int startField = slot == 0 ? 146 : workField + 6;
				details.date(uid, startField, slot == 0 ? assignment.getBaselineStart() : assignment.getBaselineStart(slot));
				details.date(uid, startField + 1, slot == 0 ? assignment.getBaselineFinish() : assignment.getBaselineFinish(slot));
				Duration work = slot == 0 ? assignment.getBaselineWork() : assignment.getBaselineWork(slot);
				Number cost = slot == 0 ? assignment.getBaselineCost() : assignment.getBaselineCost(slot);
				if (work != null) {
					details.number(uid, workField, work(work, project));
				}
				if (cost != null) {
					details.number(uid, slot == 0 ? 32 : workField + 1, cost.doubleValue() * 100);
				}
			}
		}
		table(streams, "TBkndAssn", assignments, 34, 110, 53, 48);
		byte[] assignmentMeta = streams.get(path("TBkndAssn", "FixedMeta"));
		int offset = 16;
		for (ResourceAssignment assignment : project.getResourceAssignments()) {
			for (int i = 1; i <= 20; i++) {
				if (assignment.getFlag(i)) {
					setBit(assignmentMeta, offset + (i <= 10 ? 20 : 25), i <= 10 ? i % 10 : i - 8);
				}
			}
			offset += 34;
		}
		details.write(streams, path("TBkndAssn", ""));

		List<byte[]> links = new ArrayList<>();
		int nextId = 1;
		for (Task task : project.getTasks()) {
			for (Relation relation : task.getPredecessors()) {
				ByteBuffer row = Mpp14Binary.buffer(20);
				row.putInt(0, relation.getUniqueID() == null ? nextId : id(relation.getUniqueID()));
				nextId++;
				row.putInt(4, id(relation.getPredecessorTask().getUniqueID()));
				row.putInt(8, id(task.getUniqueID()));
				row.putShort(12, (short) relation.getType().getValue());
				Duration lag = relation.getLag();
				double minutes = lag == null ? 0 : lag.convertUnits(TimeUnit.MINUTES, project.getProjectProperties()).getDuration();
				row.putInt(14, Math.toIntExact(Math.round(Mpp14Binary.finite(minutes * 10))));
				row.putShort(18, (short) 3);
				links.add(row.array());
			}
		}
		table(streams, "TBkndCons", links, 10, 20, 9, 48);
		new Mpp14Variables().write(streams, path("TBkndCons", ""));
	}

	private static void table(Map<String, byte[]> streams, String name, List<byte[]> rows,
		int metaSize, int rowSize, int meta2Size, int row2Size) throws IOException {
		ByteArrayOutputStream data = new ByteArrayOutputStream();
		for (byte[] row : rows) {
			data.write(row);
		}
		streams.put(path(name, "FixedData"), data.toByteArray());
		streams.put(path(name, "FixedMeta"), Mpp14Binary.fixedMeta(metaSize, rows.size(), rowSize));
		streams.put(path(name, "Fixed2Data"), new byte[Math.multiplyExact(rows.size(), row2Size)]);
		streams.put(path(name, "Fixed2Meta"), Mpp14Binary.fixedMeta(meta2Size, rows.size(), row2Size));
	}

	private static void setBit(byte[] data, int offset, int bit) {
		data[offset + bit / 8] |= (byte) (1 << (bit % 8));
	}

	private static String path(String table, String stream) {
		return "   114/" + table + "/" + stream;
	}

	private static int id(Integer value) throws IOException {
		if (value == null || value < 0) {
			throw new IOException("Missing or invalid MPP identifier: " + value);
		}
		return value;
	}

	private static double hundredths(Number value) {
		return value == null ? 0 : Mpp14Binary.finite(value.doubleValue() * 100);
	}

	private static double rate(Rate value, ProjectFile project) throws IOException {
		if (value == null) {
			return 0;
		}
		if (value.getAmount() == 0 || value.getUnits() == TimeUnit.HOURS) {
			return Mpp14Binary.finite(value.getAmount());
		}
		if (value.getUnits() == null) {
			throw new IOException("Missing MPP resource rate unit");
		}
		double hours = switch (value.getUnits()) {
			case MINUTES, DAYS, WEEKS, MONTHS, YEARS -> Duration.getInstance(1, value.getUnits())
				.convertUnits(TimeUnit.HOURS, project.getProjectProperties()).getDuration();
			default -> throw new IOException("Unsupported MPP resource rate unit: " + value.getUnits());
		};
		if (!Double.isFinite(hours) || hours <= 0) {
			throw new IOException("Invalid working hours for MPP rate conversion");
		}
		return Mpp14Binary.finite(value.getAmount() / hours);
	}

	private static double work(Duration value, ProjectFile project) {
		return value == null ? 0 : Mpp14Binary.finite(value.convertUnits(TimeUnit.MINUTES, project.getProjectProperties()).getDuration() * 1000);
	}
}
