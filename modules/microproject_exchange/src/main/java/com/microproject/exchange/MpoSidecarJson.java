/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import static com.microproject.exchange.MpoJsonValues.*;

/**
	* MSPDI snapshot of an MPOF container and the task-identity map that the sidecars are keyed by.
	* Each sidecar entry has its own reader/writer class: {@link MpoViewStateJson},
	* {@link MpoTaskExtensionsJson}, {@link MpoBaselineProfilesJson} and {@link MpoTaskSchedulesJson},
	* sharing {@link MpoJsonValues} and {@link MpoCalendarJson} (#1873, #2576).
	*/
final class MpoSidecarJson {
	private static final ObjectMapper JSON = MpoFileImporter.JSON;

	private MpoSidecarJson() {
	}

	static byte[] serializeProjectXml(Project project) throws IOException {
		return serializeProject(project).xml();
	}

	static SerializedProjectXml serializeProject(Project project) throws IOException {
		ByteArrayOutputStream xml = new ByteArrayOutputStream();
		com.microproject.exchange.serialize.MSPDISerializer serializer = new com.microproject.exchange.serialize.MSPDISerializer();
		try {
			serializer.saveEmbeddedMpoProjectOrThrow(project, xml);
			var assignmentUids = serializer.exportedAssignmentUniqueIds();
			return new SerializedProjectXml(MpoAggregateAssignments.normalizeXml(xml.toByteArray(), assignmentUids), assignmentUids);
		} catch (Exception exception) {
			if (exception instanceof IOException io) throw io;
			throw new IOException("Unable to serialize mpo project snapshot", exception);
		}
	}

	static String taskIdentitiesFor(Project project, byte[] projectXml) throws IOException {
		ObjectNode root = JSON.createObjectNode();
		try {
			javax.xml.parsers.DocumentBuilderFactory factory = MpoFileImporter.secureDocumentBuilderFactory();
			org.w3c.dom.Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(projectXml));
			org.w3c.dom.NodeList xmlTasks = MspdiProjectBoundary.snapshot(document.getElementsByTagName("Task"));
			java.util.Iterator<Task> modelTasks = MpoExternalPredecessors.localOutline(project, document, root);
			for (int i = 0; i < xmlTasks.getLength() && modelTasks.hasNext(); i++) {
				org.w3c.dom.Element xmlTask = (org.w3c.dom.Element) xmlTasks.item(i);
				String nullValue = childText(xmlTask, "IsNull");
				if (nullValue == null) nullValue = childText(xmlTask, "Null");
				if ("1".equals(nullValue == null ? null : nullValue.trim())) continue;
				String uid = childText(xmlTask, "UID");
				if (uid != null) {
					Task task = modelTasks.next();
					root.put(String.valueOf(task.getUniqueId()), Long.parseLong(uid));
				}
			}
			return MpoFileImporter.jsonText(root);
		} catch (Exception exception) {
			throw new IOException("Unable to build mpo task identity map", exception);
		}
	}

	/** Direct-child lookup; searching the subtree of every task is quadratic in practice. */
	static String childText(org.w3c.dom.Element parent, String name) {
		for (org.w3c.dom.Node child = parent.getFirstChild(); child != null; child = child.getNextSibling())
			if (name.equals(child.getNodeName())) return child.getTextContent();
		return null;
	}

	/**
	 * True for a task that this document writes to content.xml. The outline of a master also shows the rows of an
	 * opened subproject, which MSPDISerializer.saveTasks leaves to their own file (#3566). Their UIDs can be the
	 * same as those of the master's tasks.
	 */
	static boolean isWritten(Project project, Task task) {
		return !task.isInSubproject() || project.isOpenedAsSubproject();
	}

	/** The outline tasks that content.xml has, in its order. */
	static java.util.Iterator<Task> writtenOutline(Project project) {
		java.util.List<Task> tasks = new java.util.ArrayList<>();
		for (java.util.Iterator<Task> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = iterator.next();
			if (isWritten(project, task)) tasks.add(task);
		}
		return tasks.iterator();
	}

	/** One pass over the written outline, for callers that would otherwise search it per task. */
	static java.util.Map<Long, Task> tasksByUniqueId(Project project) {
		java.util.Map<Long, Task> tasks = new java.util.HashMap<>();
		for (java.util.Iterator<Task> iterator = writtenOutline(project); iterator.hasNext();) {
			Task task = iterator.next();
			tasks.putIfAbsent(Long.valueOf(task.getUniqueId()), task);
		}
		return tasks;
	}

	static java.util.Map<Long, Long> resourceIdentitiesForMpo(Project project) throws IOException {
		return com.microproject.exchange.serialize.MPXConverter.exportedResourceIdentities(project);
	}

	static java.util.Map<Long, Long> readTaskIdentities(byte[] json) throws IOException {
		JsonNode root = MpoFileImporter.readTree(json);
		if (!root.isObject()) throw new IOException("Invalid mpo task identity map");
		java.util.Map<Long, Long> result = new java.util.LinkedHashMap<>();
		for (java.util.Map.Entry<String, JsonNode> entry : root.properties()) {
			try {
				result.put(Long.valueOf(entry.getKey()), Long.valueOf(integralLong(entry.getValue(), "taskUid")));
			} catch (NumberFormatException exception) {
				throw new IOException("Invalid mpo task identity", exception);
			}
		}
		return result;
	}
}
