/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.BaselineAssignmentProfile;
import com.microproject.model.assignment.BaselineAssignmentProfile.Bucket;
import com.microproject.model.assignment.BaselineAssignmentProfile.Contour;
import com.microproject.model.resource.Resource;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.TaskSnapshot;
import static com.microproject.exchange.MpoCalendarJson.*;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoCalendarJson.*;

/** Writes and reads the baseline profile sidecar: per-slot assignment profiles, fixed-cost profiles and contours (#2576). */
final class MpoBaselineProfilesJson {
	private static final ObjectMapper JSON = MpoFileImporter.JSON;
	private static final int MAX_RECORD_COUNT = MpoFileImporter.MAX_RECORD_COUNT;

	private MpoBaselineProfilesJson() {
	}

	static byte[] baselineProfilesJson(Project project, String taskIdentities,
		java.util.Map<Long, Long> resourceIdentities) throws IOException {
		try {
			JsonNode taskUidMap = MpoFileImporter.readTree(taskIdentities);
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 1);
			var tasks = root.putArray("tasks");
			for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
				Task task = (Task) iterator.next();
				JsonNode serializedTaskUid = taskUidMap.path(String.valueOf(task.getUniqueId()));
				if (!serializedTaskUid.canConvertToLong()) continue;
				for (int slot = 0; slot < Snapshottable.CURRENT.intValue(); slot++) {
					if (!(task.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot)) continue;
					ObjectNode taskNode = tasks.addObject();
					taskNode.put("taskUid", serializedTaskUid.longValue());
					taskNode.put("slot", slot);
					taskNode.put("fixedCostAccrual", snapshot.getFixedCostAccrual());
					com.microproject.model.calendar.WorkCalendar fixedCostCalendar = snapshot.getFixedCostCalendar();
					if (fixedCostCalendar == null) fixedCostCalendar = task.getEffectiveWorkCalendar();
					writeCalendar(taskNode.putObject("fixedCostCalendar"), fixedCostCalendar);
					var profiles = taskNode.putArray("profiles");
					for (BaselineAssignmentProfile profile : snapshot.captureBaselineProfiles(task, slot))
						writeBaselineProfile(profiles.addObject(), profile, resourceIdentities);
					var fixedCostProfiles = taskNode.putArray("rolledUpFixedCosts");
					for (TaskSnapshot.FixedCostProfile profile : snapshot.getRolledUpFixedCostProfiles())
						writeFixedCostProfile(fixedCostProfiles.addObject(), profile);
				}
			}
			return MpoFileImporter.jsonBytes(root);
		} catch (IOException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new IOException("Unable to serialize mpo baseline profiles", exception);
		}
	}

	static void writeBaselineProfile(ObjectNode node, BaselineAssignmentProfile profile,
		java.util.Map<Long, Long> resourceIdentities) throws IOException {
		Long resourceUid = resourceIdentities.get(Long.valueOf(profile.resourceUniqueId()));
		if (resourceUid == null) throw new IOException("Missing serialized resource identity for baseline profile");
		node.put("profileUid", profile.profileId());
		node.put("resourceUid", resourceUid.longValue());
		node.put("start", profile.start());
		node.put("finish", profile.finish());
		node.put("duration", profile.duration());
		node.put("units", profile.units());
		node.put("rate", profile.rate());
		node.put("rateUnit", profile.rateUnit());
		node.put("requestDemandType", profile.requestDemandType());
		node.put("costRateIndex", profile.costRateIndex());
		node.put("delay", profile.delay());
		node.put("levelingDelay", profile.levelingDelay());
		node.put("overtimeWork", profile.overtimeWork());
		writeContour(node.putObject("workContour"), profile.workContour());
		writeContour(node.putObject("costContour"), profile.costContour());
		writeCalendar(node.putObject("calendar"), profile.calendarCopy());
	}

	static void writeFixedCostProfile(ObjectNode node, TaskSnapshot.FixedCostProfile profile) {
		node.put("cost", profile.fixedCost());
		node.put("accrual", profile.accrualCode());
		node.put("start", profile.start());
		node.put("finish", profile.finish());
		node.put("rawDuration", profile.rawDuration());
		writeCalendar(node.putObject("calendar"), profile.calendarCopy());
	}

	static void writeContour(ObjectNode node, Contour contour) {
		node.put("type", contour.type());
		var buckets = node.putArray("buckets");
		for (Bucket bucket : contour.buckets()) {
			ObjectNode item = buckets.addObject();
			item.put("duration", bucket.duration());
			item.put("units", bucket.units());
		}
	}

	static void restoreBaselineProfiles(Project project, byte[] bytes) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode tasks = root.path("tasks");
		int version = requiredInt(root, "version");
		if (version != 1 || !tasks.isArray() || tasks.size() > MAX_RECORD_COUNT)
			throw new IOException("Invalid mpo baseline profile data");
		java.util.ArrayList<BaselineProfilesReplacement> replacements = new java.util.ArrayList<>();
		java.util.HashSet<String> seenSlots = new java.util.HashSet<>();
		int profileCount = 0;
		java.util.Map<Long, Task> byUniqueId = MpoSidecarJson.tasksByUniqueId(project);
		for (JsonNode taskNode : tasks) {
			JsonNode taskUidNode = taskNode.path("taskUid");
			JsonNode slotNode = taskNode.path("slot");
			JsonNode profilesNode = taskNode.path("profiles");
			if (!profilesNode.isArray() || profilesNode.size() > MAX_RECORD_COUNT)
				throw new IOException("Invalid mpo baseline task slot");
			long taskUid = integralLong(taskUidNode, "taskUid");
			int slot = integralInt(slotNode, "slot");
			int accrualCode = requiredInt(taskNode, "fixedCostAccrual");
			try {
				com.microproject.model.costing.Accrual.Kind.fromCode(accrualCode);
			} catch (IllegalArgumentException exception) {
				throw new IOException("Invalid mpo baseline fixed-cost accrual", exception);
			}
			Integer fixedCostAccrual = Integer.valueOf(accrualCode);
			com.microproject.model.calendar.WorkCalendar fixedCostCalendar = taskNode.has("fixedCostCalendar")
				? readCalendar(taskNode.path("fixedCostCalendar")) : null;
			java.util.List<TaskSnapshot.FixedCostProfile> rolledUpFixedCosts = taskNode.has("rolledUpFixedCosts")
				? readFixedCostProfiles(taskNode.path("rolledUpFixedCosts")) : null;
			if (taskUid <= 0L || slot < 0 || slot >= Snapshottable.CURRENT.intValue())
				throw new IOException("MPO baseline profile references an invalid task or slot");
			String slotKey = taskUid + ":" + slot;
			if (!seenSlots.add(slotKey)) throw new IOException("Duplicate mpo baseline profile task slot");
			Task task = byUniqueId.get(Long.valueOf(taskUid));
			if (!(task instanceof NormalTask normalTask)
					|| !(normalTask.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot))
				throw new IOException("MPO baseline profile references a missing task snapshot uid=" + taskUid
					+ " slot=" + slot);
			java.util.ArrayList<Assignment> assignments = new java.util.ArrayList<>();
			java.util.HashSet<Long> profileIds = new java.util.HashSet<>();
			for (JsonNode profileNode : profilesNode) {
				if (++profileCount > MAX_RECORD_COUNT) throw new IOException("MPO contains too many baseline profiles");
				BaselineAssignmentProfile profile = readBaselineProfile(profileNode);
				if (!profileIds.add(Long.valueOf(profile.profileId())))
					throw new IOException("Duplicate profile identity in mpo baseline slot");
				Resource resource = project.getResourcePool().findById(profile.resourceUniqueId());
				if (resource == null) throw new IOException("MPO baseline profile references an unknown resource uid="
					+ profile.resourceUniqueId());
				try {
					assignments.add(profile.restore(normalTask, resource));
				} catch (RuntimeException exception) {
					throw new IOException("Invalid mpo baseline profile for task uid=" + taskUid + " slot=" + slot,
						exception);
				}
			}
			if (fixedCostCalendar == null) fixedCostCalendar = normalTask.getEffectiveWorkCalendar();
			fixedCostCalendar = TaskSnapshot.copyCalendarForSnapshot(fixedCostCalendar);
			replacements.add(new BaselineProfilesReplacement(normalTask, slot, snapshot, assignments,
				fixedCostAccrual, fixedCostCalendar, rolledUpFixedCosts));
		}
		for (BaselineProfilesReplacement replacement : replacements)
			replacement.snapshot().replaceBaselineRollupAssignments(replacement.task(), replacement.slot(),
				replacement.assignments());
		for (BaselineProfilesReplacement replacement : replacements)
			if (replacement.fixedCostAccrual() != null)
				replacement.snapshot().setFixedCostAccrual(replacement.fixedCostAccrual().intValue());
		for (BaselineProfilesReplacement replacement : replacements)
			replacement.snapshot().setPreparedFixedCostCalendar(replacement.fixedCostCalendar());
		for (BaselineProfilesReplacement replacement : replacements)
			if (replacement.rolledUpFixedCosts() != null)
				replacement.snapshot().setPreparedRolledUpFixedCostProfiles(replacement.rolledUpFixedCosts());
	}

	static java.util.List<TaskSnapshot.FixedCostProfile> readFixedCostProfiles(JsonNode node) throws IOException {
		if (!node.isArray() || node.size() > MAX_RECORD_COUNT)
			throw new IOException("Invalid mpo rolled-up fixed-cost profiles");
		java.util.ArrayList<TaskSnapshot.FixedCostProfile> profiles = new java.util.ArrayList<>(node.size());
		for (JsonNode profile : node) {
			JsonNode cost = profile.path("cost");
			if (!cost.isNumber() || !Double.isFinite(cost.doubleValue()))
				throw new IOException("Invalid mpo rolled-up fixed cost");
			int accrual = requiredInt(profile, "accrual");
			long start = integralLong(profile.path("start"), "start");
			long finish = integralLong(profile.path("finish"), "finish");
			long rawDuration = integralLong(profile.path("rawDuration"), "rawDuration");
			com.microproject.model.calendar.WorkCalendar calendar = readCalendar(profile.path("calendar"));
			try {
				profiles.add(new TaskSnapshot.FixedCostProfile(cost.doubleValue(), accrual, start, finish,
					rawDuration, calendar));
			} catch (RuntimeException exception) {
				throw new IOException("Invalid mpo rolled-up fixed-cost profile", exception);
			}
		}
		return java.util.List.copyOf(profiles);
	}

	static BaselineAssignmentProfile readBaselineProfile(JsonNode node) throws IOException {
		try {
			return new BaselineAssignmentProfile(requiredNonZeroLong(node, "profileUid"),
				requiredPositiveLong(node, "resourceUid"), requiredLong(node, "start"), requiredLong(node, "finish"),
				requiredLong(node, "duration"), requiredFiniteDouble(node, "units"),
				requiredFiniteDouble(node, "rate"), requiredInt(node, "rateUnit"), requiredInt(node, "requestDemandType"),
				requiredInt(node, "costRateIndex"), requiredLong(node, "delay"), requiredLong(node, "levelingDelay"),
				requiredLong(node, "overtimeWork"), readContour(node.path("workContour")),
				readContour(node.path("costContour")), readCalendar(node.path("calendar")));
		} catch (RuntimeException exception) {
			throw new IOException("Invalid mpo baseline assignment profile", exception);
		}
	}

	static Contour readContour(JsonNode node) throws IOException {
		JsonNode bucketsNode = node.path("buckets");
		if (!bucketsNode.isArray() || bucketsNode.size() > MAX_RECORD_COUNT)
			throw new IOException("Invalid mpo baseline contour");
		int type = integralInt(node.path("type"), "type");
		java.util.ArrayList<Bucket> buckets = new java.util.ArrayList<>();
		for (JsonNode bucket : bucketsNode) {
			if (!bucket.path("units").isNumber() || !Double.isFinite(bucket.path("units").doubleValue()))
				throw new IOException("Invalid mpo baseline contour bucket");
			buckets.add(new Bucket(integralLong(bucket.path("duration"), "duration"), bucket.path("units").doubleValue()));
		}
		return new Contour(type, buckets);
	}

	private record BaselineProfilesReplacement(NormalTask task, int slot, TaskSnapshot snapshot,
		java.util.List<Assignment> assignments, Integer fixedCostAccrual,
		com.microproject.model.calendar.WorkCalendar fixedCostCalendar,
		java.util.List<TaskSnapshot.FixedCostProfile> rolledUpFixedCosts) { }
}
