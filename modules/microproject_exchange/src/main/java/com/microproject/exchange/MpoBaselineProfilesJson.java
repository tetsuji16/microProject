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
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.model.calendar.WorkingCalendar;
import static com.microproject.exchange.MpoCalendarJson.*;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoCalendarJson.*;

/**
 * Writes and reads the baseline profile sidecar: per-slot assignment profiles, fixed-cost profiles and contours (#2576).
 * Version 2 stores each distinct calendar once in {@code calendars} and refers to it by id (#3348); version 1
 * repeats the whole calendar at every use and is still written when there is no baseline.
 */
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
			root.put("version", 2);
			CalendarTable calendars = new CalendarTable(root.putArray("calendars"));
			var tasks = root.putArray("tasks");
			for (java.util.Iterator<?> iterator = MpoSidecarJson.writtenOutline(project); iterator.hasNext();) {
				Task task = (Task) iterator.next();
				if (MpoExternalPredecessors.isLinkOnlyReference(project, task)) continue;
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
					taskNode.put("fixedCostCalendarRef", calendars.reference(fixedCostCalendar));
					var profiles = taskNode.putArray("profiles");
					for (BaselineAssignmentProfile profile : snapshot.captureBaselineProfiles(task, slot))
						writeBaselineProfile(profiles.addObject(), profile, resourceIdentities, calendars);
					writeUnassigned(taskNode, task, snapshot);
					var fixedCostProfiles = taskNode.putArray("rolledUpFixedCosts");
					for (TaskSnapshot.FixedCostProfile profile : snapshot.getRolledUpFixedCostProfiles())
						writeFixedCostProfile(fixedCostProfiles.addObject(), profile, calendars);
				}
			}
			if (tasks.isEmpty()) {
				// Nothing uses the table, so releases that know only version 1 can still open the file.
				root.put("version", 1);
				root.remove("calendars");
			}
			return MpoFileImporter.jsonBytes(root);
		} catch (IOException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new IOException("Unable to serialize mpo baseline profiles", exception);
		}
	}

	private static void writeBaselineProfile(ObjectNode node, BaselineAssignmentProfile profile,
		java.util.Map<Long, Long> resourceIdentities, CalendarTable calendars) throws IOException {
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
		node.put("calendarRef", calendars.reference(profile.calendarCopy()));
	}

	/**
	 * The baseline work set before a resource was assigned. An unassigned task states it in the embedded
	 * XML, as its unassigned assignment; an assigned one has no such row (#3391).
	 */
	private static void writeUnassigned(ObjectNode taskNode, Task task, TaskSnapshot snapshot) {
		if (!(task instanceof NormalTask normal) || !normal.hasRealAssignments()) return;
		Assignment unassigned = snapshot.findAssignment(ResourceImpl.getUnassignedInstance());
		if (unassigned == null) return;
		long work = unassigned.work(0L, Long.MAX_VALUE);
		if (work <= 0L) return;
		ObjectNode node = taskNode.putObject("unassigned");
		node.put("start", unassigned.getStart());
		node.put("finish", unassigned.getFinish());
		node.put("work", work);
	}

	private record UnassignedShare(long start, long finish, long work) { }

	private static UnassignedShare readUnassigned(JsonNode node) throws IOException {
		if (node.isMissingNode()) return null;
		long start = integralLong(node.path("start"), "start");
		long finish = integralLong(node.path("finish"), "finish");
		long work = integralLong(node.path("work"), "work");
		if (work <= 0L || finish < start) throw new IOException("Invalid mpo unassigned baseline share");
		return new UnassignedShare(start, finish, work);
	}

	private static void restoreUnassigned(BaselineProfilesReplacement replacement) throws IOException {
		UnassignedShare share = replacement.unassigned();
		if (share == null) return;
		try {
			Assignment unassigned = replacement.task().getBaselineAssignment(ResourceImpl.getUnassignedInstance(),
					Integer.valueOf(replacement.slot()), true);
			unassigned.importBaselineValues(Long.valueOf(share.start()),
					share.finish() > share.start() ? Long.valueOf(share.finish()) : null, Long.valueOf(share.work()));
		} catch (RuntimeException exception) {
			throw new IOException("Invalid mpo unassigned baseline share", exception);
		}
	}

	private static void writeFixedCostProfile(ObjectNode node, TaskSnapshot.FixedCostProfile profile,
			CalendarTable calendars) {
		node.put("cost", profile.fixedCost());
		node.put("accrual", profile.accrualCode());
		node.put("start", profile.start());
		node.put("finish", profile.finish());
		node.put("rawDuration", profile.rawDuration());
		node.put("calendarRef", calendars.reference(profile.calendarCopy()));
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
		if (version != 1 && version != 2 || !tasks.isArray() || tasks.size() > MAX_RECORD_COUNT)
			throw new IOException("Invalid mpo baseline profile data");
		CalendarSource calendars = version == 1 ? new CalendarSource(null) : CalendarSource.read(root.path("calendars"));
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
			com.microproject.model.calendar.WorkCalendar fixedCostCalendar =
				version == 1 && !taskNode.has("fixedCostCalendar") ? null
					: calendars.calendar(taskNode, "fixedCostCalendar");
			java.util.List<TaskSnapshot.FixedCostProfile> rolledUpFixedCosts = taskNode.has("rolledUpFixedCosts")
				? readFixedCostProfiles(taskNode.path("rolledUpFixedCosts"), calendars) : null;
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
				BaselineAssignmentProfile profile = readBaselineProfile(profileNode, calendars);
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
				fixedCostAccrual, fixedCostCalendar, rolledUpFixedCosts, readUnassigned(taskNode.path("unassigned"))));
		}
		calendars.requireAllUsed();
		for (BaselineProfilesReplacement replacement : replacements)
			replacement.snapshot().replaceBaselineRollupAssignments(replacement.task(), replacement.slot(),
				replacement.assignments());
		for (BaselineProfilesReplacement replacement : replacements) restoreUnassigned(replacement);
		for (BaselineProfilesReplacement replacement : replacements)
			if (replacement.fixedCostAccrual() != null)
				replacement.snapshot().setFixedCostAccrual(replacement.fixedCostAccrual().intValue());
		for (BaselineProfilesReplacement replacement : replacements)
			replacement.snapshot().setPreparedFixedCostCalendar(replacement.fixedCostCalendar());
		for (BaselineProfilesReplacement replacement : replacements)
			if (replacement.rolledUpFixedCosts() != null)
				replacement.snapshot().setPreparedRolledUpFixedCostProfiles(replacement.rolledUpFixedCosts());
	}

	private static java.util.List<TaskSnapshot.FixedCostProfile> readFixedCostProfiles(JsonNode node,
			CalendarSource calendars) throws IOException {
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
			com.microproject.model.calendar.WorkCalendar calendar = calendars.calendar(profile, "calendar");
			try {
				profiles.add(new TaskSnapshot.FixedCostProfile(cost.doubleValue(), accrual, start, finish,
					rawDuration, calendar));
			} catch (RuntimeException exception) {
				throw new IOException("Invalid mpo rolled-up fixed-cost profile", exception);
			}
		}
		return java.util.List.copyOf(profiles);
	}

	private static BaselineAssignmentProfile readBaselineProfile(JsonNode node, CalendarSource calendars)
			throws IOException {
		try {
			return new BaselineAssignmentProfile(requiredNonZeroLong(node, "profileUid"),
				requiredPositiveLong(node, "resourceUid"), requiredLong(node, "start"), requiredLong(node, "finish"),
				requiredLong(node, "duration"), requiredFiniteDouble(node, "units"),
				requiredFiniteDouble(node, "rate"), requiredInt(node, "rateUnit"), requiredInt(node, "requestDemandType"),
				requiredInt(node, "costRateIndex"), requiredLong(node, "delay"), requiredLong(node, "levelingDelay"),
				requiredLong(node, "overtimeWork"), readContour(node.path("workContour")),
				readContour(node.path("costContour")), calendars.calendar(node, "calendar"));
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

	/**
	 * Distinct calendar definitions of one entry. Two calendars share an id only when everything written for
	 * them is equal; a shared name or hash is not enough, because a JSON node compares its whole content.
	 */
	static final class CalendarTable {
		private final tools.jackson.databind.node.ArrayNode array;
		private final Map<JsonNode, Integer> ids = new java.util.HashMap<>();

		CalendarTable(tools.jackson.databind.node.ArrayNode array) {
			this.array = array;
		}

		int reference(com.microproject.model.calendar.WorkCalendar calendar) {
			ObjectNode definition = JSON.createObjectNode();
			writeCalendar(definition, calendar);
			Integer id = ids.get(definition);
			if (id == null) {
				id = Integer.valueOf(ids.size());
				ids.put(definition, id);
				ObjectNode item = array.addObject();
				item.put("id", id.intValue());
				item.set("calendar", definition);
			}
			return id.intValue();
		}
	}

	/** Resolves a calendar use: inline in version 1 (no table), by id in version 2. */
	private static final class CalendarSource {
		private final Map<Integer, JsonNode> definitions;
		private final java.util.Set<Integer> used = new java.util.HashSet<>();

		CalendarSource(Map<Integer, JsonNode> definitions) {
			this.definitions = definitions;
		}

		static CalendarSource read(JsonNode table) throws IOException {
			if (!table.isArray() || table.size() > MAX_RECORD_COUNT)
				throw new IOException("Invalid mpo baseline calendar table");
			Map<Integer, JsonNode> definitions = new java.util.HashMap<>();
			java.util.Set<JsonNode> seen = new java.util.HashSet<>();
			for (JsonNode item : table) {
				int id = integralInt(item.path("id"), "id");
				JsonNode definition = item.path("calendar");
				if (definitions.put(Integer.valueOf(id), definition) != null || !seen.add(definition))
					throw new IOException("Duplicate mpo baseline calendar id=" + id);
			}
			return new CalendarSource(definitions);
		}

		/** A new calendar for every use, so that the histories stay independent of each other. */
		WorkingCalendar calendar(JsonNode node, String field) throws IOException {
			if (definitions == null) return readCalendar(node.path(field));
			int id = integralInt(node.path(field + "Ref"), field + "Ref");
			JsonNode definition = definitions.get(Integer.valueOf(id));
			if (definition == null || node.has(field))
				throw new IOException("MPO baseline profile references a missing calendar id=" + id);
			used.add(Integer.valueOf(id));
			return readCalendar(definition);
		}

		void requireAllUsed() throws IOException {
			if (definitions != null && used.size() != definitions.size())
				throw new IOException("MPO baseline calendar table has an unreferenced calendar");
		}
	}

	private record BaselineProfilesReplacement(NormalTask task, int slot, TaskSnapshot snapshot,
		java.util.List<Assignment> assignments, Integer fixedCostAccrual,
		com.microproject.model.calendar.WorkCalendar fixedCostCalendar,
		java.util.List<TaskSnapshot.FixedCostProfile> rolledUpFixedCosts, UnassignedShare unassigned) { }
}
