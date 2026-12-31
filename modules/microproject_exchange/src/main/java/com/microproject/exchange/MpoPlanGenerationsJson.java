/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.FrozenCalendar;
import com.microproject.schedule.ccpm.PlanGenerations;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import static com.microproject.exchange.MpoJsonValues.*;

/** Versioned, bounded MPO sidecar for frozen CCPM plan generations. */
final class MpoPlanGenerationsJson {
	private static final ObjectMapper JSON = MpoFileImporter.JSON;
	private static final int MAX_RECORDS = 100_000;
	private static final int MAX_BYTES = MpoFileImporter.MAX_ENTRY_BYTES;
	private static final Set<String> ROOT_FIELDS = Set.of("version", "calendars", "active", "archived");
	private static final Set<String> PLAN_FIELDS = Set.of("id", "baseline", "calendarRef", "activities", "priorObservations");
	private static final Set<String> ACTIVITY_FIELDS = Set.of("id", "name", "start", "finish", "durationMillis", "constraintType", "constraintDate", "slack", "calendarRef", "dependencies", "resourcePredecessors");

	private MpoPlanGenerationsJson() { }

	static byte[] write(PlanGenerations generations) throws IOException {
		if (generations == null) throw new IOException("Missing CCPM generations");
		if (generations.active() == null && generations.archived().isEmpty()) throw new IOException("Empty MPO CCPM generations");
		try {
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 1);
			ArrayNode calendars = root.putArray("calendars");
			CalendarTable table = new CalendarTable(calendars);
			if (generations.active() == null) root.putNull("active");
			else root.set("active", plan(generations.active(), table));
			ArrayNode archived = root.putArray("archived");
			for (PlanGenerations.Archive item : generations.archived()) {
				ObjectNode node = archived.addObject();
				node.set("plan", plan(item.plan(), table));
				ArrayNode actuals = node.putArray("actuals");
				for (var entry : new java.util.TreeMap<>(item.actuals()).entrySet()) {
					ObjectNode actual = actuals.addObject();
					actual.put("taskId", entry.getKey().longValue());
					actual.put("start", entry.getValue().start()); actual.put("finish", entry.getValue().finish());
				}
				ArrayNode observations = node.putArray("observations");
				for (var point : item.observations()) writePoint(observations.addObject(), point);
				ArrayNode retractions = node.putArray("retractions");
				for (var retraction : item.retractions()) writeRetraction(retractions.addObject(), retraction);
			}
			byte[] bytes = JSON.writeValueAsBytes(root);
			if (bytes.length > MAX_BYTES) throw new IOException("MPO CCPM generations exceed entry size limit");
			read(bytes);
			return bytes;
		} catch (RuntimeException exception) {
			throw new IOException("Could not encode MPO CCPM generations", exception);
		}
	}

	static PlanGenerations read(byte[] bytes) throws IOException {
		if (bytes == null || bytes.length == 0) throw new IOException("Empty MPO CCPM generations entry");
		if (bytes.length > MAX_BYTES) throw new IOException("MPO CCPM generations exceed entry size limit");
		JsonNode root = MpoFileImporter.readTree(bytes);
		requireObject(root, ROOT_FIELDS, "CCPM generations");
		if (requiredInt(root, "version") != 1) throw new IOException("Unsupported MPO CCPM generations version");
		JsonNode calendarNodes = array(root, "calendars", "CCPM calendars");
		Map<Integer, FrozenCalendar> calendars = new HashMap<>();
		for (JsonNode item : calendarNodes) {
			requireObject(item, Set.of("id", "calendar"), "CCPM calendar");
			int id = requiredInt(item, "id");
			if (id < 0 || calendars.putIfAbsent(Integer.valueOf(id), FrozenCalendar.capture(MpoCalendarJson.readCalendar(item.path("calendar")))) != null)
				throw new IOException("Duplicate or invalid MPO CCPM calendar id");
		}
		Set<Integer> usedCalendars = new HashSet<>();
		JsonNode activeNode = root.path("active");
		PlanGenerations.Plan active = activeNode.isNull() ? null : plan(activeNode, calendars, usedCalendars);
		JsonNode archiveNodes = array(root, "archived", "CCPM archived generations");
		List<PlanGenerations.Archive> archived = new ArrayList<>(archiveNodes.size());
		Set<UUID> generationIds = new HashSet<>();
		if (active != null) generationIds.add(active.id());
		for (JsonNode item : archiveNodes) {
			requireObject(item, Set.of("plan", "actuals", "observations", "retractions"), "CCPM archived generation");
			PlanGenerations.Plan plan = plan(item.path("plan"), calendars, usedCalendars);
			if (!generationIds.add(plan.id())) throw new IOException("Duplicate MPO CCPM generation id");
			Map<Long, PlanGenerations.Actual> actuals = new LinkedHashMap<>();
			JsonNode actualNodes = array(item, "actuals", "CCPM actuals");
			for (JsonNode value : actualNodes) {
				requireObject(value, Set.of("taskId", "start", "finish"), "CCPM actual");
				long id = requiredNonZeroLong(value, "taskId");
				if (!plan.activities().containsKey(id) || actuals.putIfAbsent(id, new PlanGenerations.Actual(requiredLong(value, "start"), requiredLong(value, "finish"))) != null)
					throw new IOException("Duplicate or dangling MPO CCPM actual task id");
			}
			JsonNode pointNodes = array(item, "observations", "CCPM observations");
			List<CriticalChainBufferHistory.Point> points = new ArrayList<>(pointNodes.size());
			Set<UUID> eventIds = new HashSet<>();
			for (JsonNode value : pointNodes) {
				CriticalChainBufferHistory.Point point = point(value);
				if (plan.priorObservations().contains(point.observationId()) || !eventIds.add(point.observationId()))
					throw new IOException("Duplicate or stale CCPM observation id");
				points.add(point);
			}
			JsonNode retractNodes = array(item, "retractions", "CCPM retractions");
			List<CriticalChainBufferHistory.Retraction> retractions = new ArrayList<>(retractNodes.size());
			for (JsonNode value : retractNodes) {
				CriticalChainBufferHistory.Retraction retraction = retraction(value);
				if (plan.priorObservations().contains(retraction.observationId()) || !eventIds.add(retraction.observationId()))
					throw new IOException("Duplicate or stale CCPM retraction id");
				retractions.add(retraction);
			}
			archived.add(new PlanGenerations.Archive(plan, actuals, points, retractions));
		}
		if (usedCalendars.size() != calendars.size()) throw new IOException("Unreferenced MPO CCPM calendar");
		return new PlanGenerations(active, archived);
	}

	private static ObjectNode plan(PlanGenerations.Plan plan, CalendarTable table) throws IOException {
		if (plan == null || plan.baseline() == null || plan.calendar() == null) throw new IOException("Invalid CCPM plan");
		ObjectNode node = JSON.createObjectNode();
		node.put("id", plan.id().toString());
		node.set("baseline", baseline(plan.baseline()));
		node.put("calendarRef", table.reference(plan.calendar()));
		ArrayNode activities = node.putArray("activities");
		for (var activity : new java.util.TreeMap<>(plan.activities()).values()) {
			ObjectNode item = activities.addObject();
			item.put("id", activity.id());
			item.put("name", activity.name() == null ? "" : activity.name());
			item.put("start", activity.start());
			item.put("finish", activity.finish());
			item.put("durationMillis", activity.durationMillis());
			item.put("constraintType", activity.constraintType());
			item.put("constraintDate", activity.constraintDate());
			item.put("slack", activity.slack());
			item.put("calendarRef", table.reference(activity.calendar()));
			ArrayNode links = item.putArray("dependencies");
			for (var link : activity.dependencies()) {
				ObjectNode edge = links.addObject();
				edge.put("predecessor", link.predecessor());
				edge.put("type", link.type());
				edge.put("lag", link.lag());
			}
			longIds(item.putArray("resourcePredecessors"), activity.resourcePredecessors());
		}
		// Store full UUID strings because observation IDs are not task identifiers.
		ArrayNode prior = node.putArray("priorObservations");
		for (UUID id : plan.priorObservations().stream().sorted().toList()) prior.add(id.toString());
		return node;
	}

	private static PlanGenerations.Plan plan(JsonNode node, Map<Integer, FrozenCalendar> calendars, Set<Integer> used) throws IOException {
		requireObject(node, PLAN_FIELDS, "CCPM plan");
		UUID id = uuid(node, "id");
		FrozenCalendar projectCalendar = calendar(node, "calendarRef", calendars, used);
		JsonNode activityNodes = array(node, "activities", "CCPM activities");
		Map<Long, PlanGenerations.Activity> activities = new LinkedHashMap<>();
		for (JsonNode value : activityNodes) {
			requireObject(value, ACTIVITY_FIELDS, "CCPM activity");
			long taskId = requiredNonZeroLong(value, "id");
			String name = requiredText(value, "name");
			if (name.length() > MpoFileImporter.MAX_JSON_STRING_CHARS) throw new IOException("CCPM task name too long");
			JsonNode dependencies = array(value, "dependencies", "CCPM dependencies");
			List<PlanGenerations.Link> links = new ArrayList<>(dependencies.size());
			for (JsonNode edge : dependencies) {
				requireObject(edge, Set.of("predecessor", "type", "lag"), "CCPM dependency");
				long predecessor = requiredNonZeroLong(edge, "predecessor");
				int type = requiredInt(edge, "type");
				if (type < 0 || type > 3) throw new IOException("Invalid CCPM dependency type");
				links.add(new PlanGenerations.Link(predecessor, type, requiredLong(edge, "lag")));
			}
			JsonNode resources = array(value, "resourcePredecessors", "CCPM resource predecessors");
			List<Long> resourcePredecessors = uniqueIds(resources, "resource predecessor");
			PlanGenerations.Activity activity = new PlanGenerations.Activity(taskId, name, requiredLong(value, "start"),
				requiredLong(value, "finish"), requiredLong(value, "durationMillis"), requiredInt(value, "constraintType"),
				requiredLong(value, "constraintDate"), requiredLong(value, "slack"), calendar(value, "calendarRef", calendars, used), links, resourcePredecessors);
			if (activity.durationMillis() < 0 || activity.finish() < activity.start()
					|| !validConstraint(activity.constraintType()) || activities.putIfAbsent(taskId, activity) != null)
				throw new IOException("Duplicate or invalid CCPM activity");
		}
		for (var activity : activities.values()) {
			for (var link : activity.dependencies()) if (link.predecessor() == activity.id() || !activities.containsKey(link.predecessor())) throw new IOException("Dangling CCPM dependency");
			for (long predecessor : activity.resourcePredecessors()) if (predecessor == activity.id() || !activities.containsKey(predecessor)) throw new IOException("Dangling CCPM resource predecessor");
		}
		CriticalChainService.Baseline baseline = baseline(node.path("baseline"));
		validateBaselineRefs(baseline, activities);
		JsonNode priorNodes = array(node, "priorObservations", "CCPM prior observations");
		Set<UUID> prior = new HashSet<>();
		for (JsonNode previous : priorNodes) if (!previous.isTextual() || !prior.add(parseUuid(previous.textValue()))) throw new IOException("Duplicate or invalid prior observation id");
		return new PlanGenerations.Plan(id, baseline, projectCalendar, activities, prior);
	}

	private static ObjectNode baseline(CriticalChainService.Baseline baseline) {
		ObjectNode node = JSON.createObjectNode();
		node.put("observationId", baseline.id());
		node.put("projectFinishMillis", baseline.projectFinishMillis());
		node.put("projectBufferMillis", baseline.projectBufferMillis());
		node.put("bufferFraction", baseline.bufferFraction());
		node.put("allResources", baseline.allResources());
		longIds(node.putArray("criticalTaskIds"), baseline.criticalTaskIds());
		longIds(node.putArray("resourceIds"), baseline.resourceIds());
		longMap(node.putObject("feedingTaskStartMillis"), baseline.feedingTaskStartMillis());
		longMap(node.putObject("feedingBufferMillis"), baseline.feedingBufferMillis());
		return node;
	}

	private static CriticalChainService.Baseline baseline(JsonNode node) throws IOException {
		requireObject(node, Set.of("observationId", "projectFinishMillis", "projectBufferMillis", "bufferFraction", "allResources", "criticalTaskIds", "resourceIds", "feedingTaskStartMillis", "feedingBufferMillis"), "CCPM baseline");
		JsonNode critical = array(node, "criticalTaskIds", "critical task ids");
		JsonNode resources = array(node, "resourceIds", "resource ids");
		List<Long> criticalIds = uniqueIds(critical, "critical task id");
		List<Long> resourceIds = uniqueIds(resources, "resource id");
		Map<Long, Long> starts = longMap(node.path("feedingTaskStartMillis"), "feeding starts");
		Map<Long, Long> buffers = longMap(node.path("feedingBufferMillis"), "feeding buffers");
		if (!starts.keySet().equals(buffers.keySet())) throw new IOException("CCPM feeding baseline maps differ");
		try {
			return new CriticalChainService.Baseline(requiredLong(node, "projectFinishMillis"), requiredLong(node, "projectBufferMillis"),
				requiredFiniteDouble(node, "bufferFraction"), criticalIds, starts, buffers,
				requiredBoolean(node, "allResources"), resourceIds).withObservationId(uuid(node, "observationId").toString());
		} catch (RuntimeException invalid) { throw new IOException("Invalid CCPM baseline", invalid); }
	}

	private static void validateBaselineRefs(CriticalChainService.Baseline baseline, Map<Long, PlanGenerations.Activity> activities) throws IOException {
		for (long id : baseline.criticalTaskIds()) if (!activities.containsKey(id)) throw new IOException("Dangling CCPM critical task id");
		for (long id : baseline.feedingTaskStartMillis().keySet()) if (!activities.containsKey(id)) throw new IOException("Dangling CCPM feeding task id");
	}

	private static void writePoint(ObjectNode node, CriticalChainBufferHistory.Point point) {
		node.put("id", point.observationId().toString());
		node.put("observedAt", point.observedAt().toString());
		node.put("actorId", point.actorId());
		node.put("actorName", point.actorName());
		node.put("progressPercent", point.progressPercent());
		node.put("consumptionPercent", point.consumptionPercent());
		node.put("zone", point.zone());
		node.put("baselineId", point.baselineId());
	}

	private static CriticalChainBufferHistory.Point point(JsonNode node) throws IOException {
		requireObject(node, Set.of("id", "observedAt", "actorId", "actorName", "progressPercent", "consumptionPercent", "zone", "baselineId"), "CCPM observation");
		try {
			return new CriticalChainBufferHistory.Point(uuid(node, "id"), Instant.parse(requiredText(node, "observedAt")),
				requiredText(node, "actorId"), requiredText(node, "actorName"),
				requiredFiniteDouble(node, "progressPercent"), requiredFiniteDouble(node, "consumptionPercent"),
				requiredText(node, "zone"), requiredText(node, "baselineId"));
		} catch (RuntimeException invalid) { throw new IOException("Invalid CCPM observation", invalid); }
	}

	private static void writeRetraction(ObjectNode node, CriticalChainBufferHistory.Retraction event) {
		node.put("id", event.observationId().toString());
		node.put("retractedAt", event.retractedAt().toString());
		node.put("actorId", event.actorId());
		node.put("actorName", event.actorName());
		node.put("reason", event.reason());
	}

	private static CriticalChainBufferHistory.Retraction retraction(JsonNode node) throws IOException {
		requireObject(node, Set.of("id", "retractedAt", "actorId", "actorName", "reason"), "CCPM retraction");
		try {
			return new CriticalChainBufferHistory.Retraction(uuid(node, "id"), Instant.parse(requiredText(node, "retractedAt")),
				requiredText(node, "actorId"), requiredText(node, "actorName"), requiredText(node, "reason"));
		} catch (RuntimeException invalid) { throw new IOException("Invalid CCPM retraction", invalid); }
	}

	private static void longIds(ArrayNode node, Iterable<Long> ids) { for (long id : ids) node.add(id); }
	private static List<Long> uniqueIds(JsonNode array, String name) throws IOException {
		List<Long> result = new ArrayList<>(array.size());
		Set<Long> seen = new HashSet<>();
		for (JsonNode value : array) {
			long id = integralLong(value, name);
			if (id == 0 || !seen.add(id)) throw new IOException("Duplicate or invalid " + name);
			result.add(Long.valueOf(id));
		}
		return result;
	}

	private static void longMap(ObjectNode node, Map<Long, Long> values) {
		for (var entry : new java.util.TreeMap<>(values).entrySet())
			node.put(Long.toString(entry.getKey().longValue()), entry.getValue().longValue());
	}

	private static Map<Long, Long> longMap(JsonNode node, String name) throws IOException {
		if (!node.isObject() || node.size() > MAX_RECORDS) throw new IOException("Invalid " + name);
		Map<Long, Long> result = new LinkedHashMap<>();
		for (var entry : node.properties()) {
			long key;
			try {
				key = Long.parseLong(entry.getKey());
			} catch (NumberFormatException bad) {
				throw new IOException("Invalid " + name + " id", bad);
			}
			if (key == 0 || result.putIfAbsent(Long.valueOf(key), integralLong(entry.getValue(), name)) != null)
				throw new IOException("Duplicate or invalid " + name + " id");
		}
		return result;
	}

	private static JsonNode array(JsonNode node, String field, String description) throws IOException {
		JsonNode result = node.path(field);
		if (!result.isArray()) throw new IOException("Invalid " + description);
		bounded(result, description);
		return result;
	}

	private static void bounded(JsonNode node, String description) throws IOException {
		if (node.size() > MAX_RECORDS) throw new IOException(description + " exceeds record limit");
	}

	private static void requireObject(JsonNode node, Set<String> fields, String description) throws IOException {
		if (!node.isObject() || node.size() != fields.size() || !fields.stream().allMatch(node::has))
			throw new IOException("Invalid fields in " + description);
	}

	private static UUID uuid(JsonNode node, String field) throws IOException {
		return parseUuid(requiredText(node, field));
	}

	private static long requiredNonZeroLong(JsonNode node, String field) throws IOException {
		long value = requiredLong(node, field);
		if (value == 0) throw new IOException("Invalid zero MPO CCPM id: " + field);
		return value;
	}

	private static UUID parseUuid(String text) throws IOException {
		try {
			UUID id = UUID.fromString(text);
			if (!id.toString().equalsIgnoreCase(text)) throw new IOException("Noncanonical CCPM UUID");
			return id;
		} catch (IllegalArgumentException invalid) {
			throw new IOException("Invalid CCPM UUID", invalid);
		}
	}

	private static FrozenCalendar calendar(JsonNode node, String field, Map<Integer, FrozenCalendar> calendars,
			Set<Integer> used) throws IOException {
		int id = requiredInt(node, field);
		FrozenCalendar result = calendars.get(id);
		if (result == null) throw new IOException("Missing MPO CCPM calendar reference");
		used.add(id);
		return result;
	}

	private static boolean validConstraint(int code) {
		return com.microproject.schedule.ConstraintType.Kind.fromCodeOrNull(code) != null;
	}

	private static final class CalendarTable {
		private final ArrayNode array;
		private final Map<JsonNode, Integer> ids = new HashMap<>();
		private final java.util.IdentityHashMap<FrozenCalendar, Integer> byIdentity = new java.util.IdentityHashMap<>();
		CalendarTable(ArrayNode array) { this.array = array; }
		int reference(FrozenCalendar frozen) {
			Integer identity = byIdentity.get(frozen);
			if (identity != null) return identity.intValue();
			var calendar = frozen.copyDefinition();
			if (calendar.getName() == null || calendar.getName().isBlank()) calendar.setName("Frozen calendar");
			ObjectNode definition = JSON.createObjectNode();
			MpoCalendarJson.writeCalendar(definition, calendar);
			Integer id = ids.get(definition);
			if (id == null) {
				id = Integer.valueOf(ids.size());
				ids.put(definition, id);
				ObjectNode item = array.addObject();
				item.put("id", id.intValue());
				item.set("calendar", definition);
			}
			byIdentity.put(frozen, id);
			return id.intValue();
		}
	}
}
