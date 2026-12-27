/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** Exact native dependency values that the standard MSPDI LinkLag projection cannot represent. */
final class MpoDependencyLags {
	static final String ENTRY = "microproject/dependency-lags.json";
	private static final int VERSION = 1;

	private MpoDependencyLags() { }

	static boolean isRequired(String formatVersion) throws IOException {
		return MpoFormatVersion.parse(formatVersion).major() >= 2;
	}

	static byte[] capture(Project project, String taskIdentities) throws IOException {
		Map<Long, Long> serializedIds = MpoSidecarJson.readTaskIdentities(
			taskIdentities.getBytes(StandardCharsets.UTF_8));
		List<LinkValue> values = new ArrayList<>();
		// A predecessor in another open project can have the UID of a task of this one (#3576).
		Set<Task> ownTasks = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (Task task : project.getTaskList()) if (MpoSidecarJson.isWritten(project, task)) ownTasks.add(task);
		for (Task successor : project.getTaskList()) {
			Long successorId = serializedIds.get(Long.valueOf(successor.getUniqueId()));
			if (successorId == null || successor.isExternal() || !ownTasks.contains(successor)) continue;
			for (Object value : successor.getPredecessorList()) {
				if (!(value instanceof Dependency dependency)
						|| !(dependency.getPredecessor() instanceof Task predecessor)) continue;
				Long predecessorId = serializedIds.get(Long.valueOf(predecessor.getUniqueId()));
				if (predecessorId == null || predecessor.isExternal() || !ownTasks.contains(predecessor)) continue;
				long lag = dependency.getLag();
				// Legacy POD encodes a zero lag with arbitrary unit bits. Preserve meaningful exact
				// milliseconds, but canonicalize this semantic zero like the MSPDI projection does.
				if (!com.microproject.datatype.Duration.isPercent(lag)
						&& !com.microproject.datatype.Duration.isElapsed(lag)
						&& com.microproject.datatype.Duration.millis(lag) == 0L) lag = 0L;
				values.add(new LinkValue(predecessorId.longValue(), successorId.longValue(),
					dependency.getDependencyKind().name(), lag));
			}
		}
		values.sort(Comparator.comparingLong(LinkValue::predecessorUid)
			.thenComparingLong(LinkValue::successorUid).thenComparing(LinkValue::type));
		Map<LinkKey, Long> keys = new HashMap<>();
		ObjectNode root = MpoFileImporter.JSON.createObjectNode();
		root.put("version", VERSION);
		ArrayNode links = root.putArray("links");
		for (LinkValue value : values) {
			LinkKey key = new LinkKey(value.predecessorUid(), value.successorUid(), value.type());
			Long existing = keys.putIfAbsent(key, Long.valueOf(value.lag()));
			if (existing != null) {
				if (existing.longValue() != value.lag())
					throw new IOException("Conflicting same-document dependencies in MPO snapshot: " + key);
				continue;
			}
			ObjectNode link = links.addObject();
			link.put("predecessorUid", value.predecessorUid());
			link.put("successorUid", value.successorUid());
			link.put("type", value.type());
			link.put("lag", value.lag());
		}
		return MpoFileImporter.jsonBytes(root);
	}

	static void restore(Project project, byte[] bytes, byte[] taskIdentities) throws IOException {
		if (bytes == null) throw new IOException("MPOF 2.x is missing its exact dependency lag entry");
		JsonNode root = MpoFileImporter.readTree(bytes);
		if (!root.path("version").canConvertToInt() || root.path("version").intValue() != VERSION
				|| !root.path("links").isArray())
			throw new IOException("Invalid MPO exact dependency lag data");
		Map<Long, Long> identityMap = MpoSidecarJson.readTaskIdentities(taskIdentities);
		Set<Long> serializedIds = new HashSet<>(identityMap.values());
		Map<LinkKey, Long> expected = new HashMap<>();
		for (JsonNode link : root.path("links")) {
			long predecessorUid = positiveLong(link, "predecessorUid");
			long successorUid = positiveLong(link, "successorUid");
			String type = requiredText(link, "type");
			long lag = requiredLong(link, "lag");
			try {
				DependencyType.Kind.valueOf(type);
			} catch (IllegalArgumentException exception) {
				throw new IOException("Invalid MPO dependency type in exact lag data", exception);
			}
			if (!serializedIds.contains(predecessorUid) || !serializedIds.contains(successorUid))
				throw new IOException("MPO exact dependency lag references a task outside content.xml");
			if (expected.putIfAbsent(new LinkKey(predecessorUid, successorUid, type), Long.valueOf(lag)) != null)
				throw new IOException("Duplicate MPO exact dependency lag record");
		}

		Map<LinkKey, List<Dependency>> actual = new HashMap<>();
		for (Task successor : project.getTaskList()) {
			if (!serializedIds.contains(Long.valueOf(successor.getUniqueId()))) continue;
			for (Object value : successor.getPredecessorList()) {
				if (!(value instanceof Dependency dependency)
						|| !(dependency.getPredecessor() instanceof Task predecessor)
					|| predecessor.isExternal() || successor.isExternal()
					|| !serializedIds.contains(Long.valueOf(predecessor.getUniqueId()))) continue;
				LinkKey key = new LinkKey(predecessor.getUniqueId(), successor.getUniqueId(),
					dependency.getDependencyKind().name());
				actual.computeIfAbsent(key, ignored -> new ArrayList<>()).add(dependency);
			}
		}
		if (!actual.keySet().containsAll(expected.keySet()))
			throw new IOException("MPO exact dependency lag records do not match content.xml links");
		for (Map.Entry<LinkKey, Long> entry : expected.entrySet())
			for (Dependency dependency : actual.get(entry.getKey())) dependency.setLag(entry.getValue().longValue());
	}

	private static long positiveLong(JsonNode node, String field) throws IOException {
		long value = requiredLong(node, field);
		if (value <= 0L) throw new IOException("Invalid MPO exact dependency lag " + field);
		return value;
	}

	private static long requiredLong(JsonNode node, String field) throws IOException {
		JsonNode value = node.get(field);
		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong())
			throw new IOException("Invalid MPO exact dependency lag " + field);
		return value.longValue();
	}

	private static String requiredText(JsonNode node, String field) throws IOException {
		JsonNode value = node.get(field);
		if (value == null || !value.isTextual() || value.textValue().isBlank())
			throw new IOException("Invalid MPO exact dependency lag " + field);
		return value.textValue();
	}

	private record LinkValue(long predecessorUid, long successorUid, String type, long lag) { }
	private record LinkKey(long predecessorUid, long successorUid, String type) { }
}
