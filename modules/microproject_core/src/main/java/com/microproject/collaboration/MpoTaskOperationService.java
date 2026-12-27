/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.collaboration;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.SubProj;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;

/** Applies validated mpo task-update operations deterministically to a snapshot. */
public final class MpoTaskOperationService {
	public void apply(Project project, Collection<OperationLog.Operation> operations) throws IOException {
		apply(project, operations, java.util.Set.of());
	}
	/** Applies a ready merge while retaining already-materialized parents as causal context. */
	public void apply(Project project, Collection<OperationLog.Operation> operations,
			java.util.Set<String> alreadyAppliedOperationIds) throws IOException {
		if (project == null) throw new IOException("Missing project for mpo operations");
		if (alreadyAppliedOperationIds == null) throw new IOException("Missing applied mpo operation generation");
		java.util.Set<String> appliedIds = java.util.Set.copyOf(alreadyAppliedOperationIds);
		List<OperationLog.Operation> ready = new OperationLog().merge(operations).ready();
		List<OperationLog.Operation> pending = ready.stream()
			.filter(operation -> !appliedIds.contains(operation.id())).toList();
		if (pending.isEmpty()) return;
		// Dependency validation reads the current graph, not calculated dates. Keep
		// other operation kinds on their original per-operation scheduling boundary:
		// summary progress and other mutations may consume intermediate schedule values.
		if (!pending.stream().allMatch(MpoTaskOperationService::isDependencyOperation)) {
			applyReady(project, pending);
			return;
		}
		int schedulingTransaction = project.fireMultipleTransaction(0, true);
		Throwable replayFailure = null;
		try {
			applyReady(project, pending);
		} catch (IOException | RuntimeException | Error failure) {
			replayFailure = failure;
			throw failure;
		} finally {
			// Replay preserves its per-operation partial-apply behavior. Recalculate the
			// retained model once whether the operation stream succeeds or stops early.
			try {
				project.fireMultipleTransaction(schedulingTransaction, false);
			} catch (RuntimeException | Error cleanupFailure) {
				if (replayFailure == null) throw cleanupFailure;
				if (cleanupFailure != replayFailure) replayFailure.addSuppressed(cleanupFailure);
			}
		}
	}

	private static boolean isDependencyOperation(OperationLog.Operation operation) {
		return "dependency.add".equals(operation.kind()) || "dependency.delete".equals(operation.kind());
	}

	private static void applyReady(Project project, List<OperationLog.Operation> operations) throws IOException {
		for (OperationLog.Operation operation : operations) {
			switch (operation.kind()) {
				case "task.create" -> applyCreate(project, operation.payload());
				case "task.update" -> applyUpdate(project, operation.payload());
				case "task.delete" -> applyDelete(project, operation.payload());
				case "task.move" -> applyMove(project, operation.payload());
				case "dependency.add" -> applyDependencyAdd(project, operation.payload());
				case "dependency.delete" -> applyDependencyDelete(project, operation.payload());
				case "assignment.add" -> applyAssignmentAdd(project, operation.payload());
				case "assignment.delete" -> applyAssignmentDelete(project, operation.payload());
				default -> throw new IOException("Unsupported mpo operation: " + operation.kind());
			}
		}
	}

	private static void applyDependencyAdd(Project project, Map<String, Object> payload) throws IOException {
		Task predecessor = findDocumentTask(project, number(payload.get("predecessorLegacyUniqueId"), "predecessorLegacyUniqueId"));
		Task successor = findDocumentTask(project, number(payload.get("successorLegacyUniqueId"), "successorLegacyUniqueId"));
		if (predecessor == null || successor == null) throw new IOException("dependency.add references an unknown task");
		DependencyType.Kind type = dependencyType(payload);
		for (java.util.Iterator<?> it = predecessor.getSuccessorList().iterator(); it.hasNext();) {
			Dependency existing = (Dependency) it.next();
			if (existing.getSuccessor() == successor && existing.getDependencyKind() == type && existing.getLag() == longNumber(payload.get("lag"), "lag")) return;
		}
		try { DependencyService.getInstance().newDependency(predecessor, successor, type, longNumber(payload.get("lag"), "lag"), null); }
		catch (Exception exception) { throw new IOException("dependency.add is invalid", exception); }
	}

	private static void applyDependencyDelete(Project project, Map<String, Object> payload) throws IOException {
		Task predecessor = findDocumentTask(project, number(payload.get("predecessorLegacyUniqueId"), "predecessorLegacyUniqueId"));
		Task successor = findDocumentTask(project, number(payload.get("successorLegacyUniqueId"), "successorLegacyUniqueId"));
		if (predecessor == null || successor == null) return;
		DependencyType.Kind type = dependencyType(payload); long lag = longNumber(payload.get("lag"), "lag");
		for (java.util.Iterator<?> it = predecessor.getSuccessorList().iterator(); it.hasNext();) { Dependency dependency = (Dependency) it.next(); if (dependency.getSuccessor() == successor && dependency.getDependencyKind() == type && dependency.getLag() == lag) { DependencyService.getInstance().remove(dependency, null, false); return; } }
	}

	private static DependencyType.Kind dependencyType(Map<String, Object> payload) throws IOException {
		int code = intNumber(payload.get("dependencyType"), "dependencyType");
		try { return DependencyType.Kind.fromCode(code); }
		catch (IllegalArgumentException exception) { throw new IOException("dependencyType is invalid", exception); }
	}

	private static void applyAssignmentAdd(Project project, Map<String, Object> payload) throws IOException {
		Task rawTask = findDocumentTask(project, number(payload.get("taskLegacyUniqueId"), "taskLegacyUniqueId"));
		if (!(rawTask instanceof NormalTask)) throw new IOException("assignment.add references a non-normal task");
		long wantedId = number(payload.get("resourceUniqueId"), "resourceUniqueId");
		Resource resource = findResource(project, wantedId);
		if (resource == null && project.getResourcePool() != null) {
			resource = project.getResourcePool().newResourceInstance();
			if (wantedId >= 1L) {
				try {
					project.getResourcePool().setResourceUniqueId(resource, wantedId);
				} catch (IllegalArgumentException taken) {
					// The id is already used by another resource in this pool: keep
					// the freshly created resource's own id instead of failing.
				}
			}
			Object name = payload.get("resourceName");
			if (name instanceof String) resource.setName((String) name);
		}
		if (resource == null) throw new IOException("assignment.add references an unknown resource");
		NormalTask task = (NormalTask) rawTask;
		for (java.util.Iterator<?> it = task.getAssignments().iterator(); it.hasNext();) { Assignment existing = (Assignment) it.next(); if (existing.getResource() == resource) return; }
		AssignmentService.getInstance().newAssignment(task, resource, decimal(payload.get("units"), "units"), longNumber(payload.get("delay"), "delay"), null, false);
	}

	private static void applyAssignmentDelete(Project project, Map<String, Object> payload) throws IOException {
		Task rawTask = findDocumentTask(project, number(payload.get("taskLegacyUniqueId"), "taskLegacyUniqueId"));
		if (!(rawTask instanceof NormalTask)) return;
		Resource resource = findResource(project, number(payload.get("resourceUniqueId"), "resourceUniqueId"));
		if (resource == null) return;
		for (java.util.Iterator<?> it = ((NormalTask) rawTask).getAssignments().iterator(); it.hasNext();) { Assignment assignment = (Assignment) it.next(); if (assignment.getResource() == resource) { AssignmentService.getInstance().remove(assignment, null, false); return; } }
	}

	private static Resource findResource(Project project, long uniqueId) {
		if (project.getResourcePool() == null) return null;
		for (Resource resource : project.getResourcePool().getResourceList()) if (resource.getUniqueId() == uniqueId) return resource;
		return null;
	}

	private static void applyMove(Project project, Map<String, Object> payload) throws IOException {
		Task task = findDocumentTask(project, legacyUniqueId(payload));
		if (task == null) throw new IOException("task.move references an unknown task");
		Object parentId = payload.get("parentLegacyUniqueId");
		Task parent = parentId == null ? null : findDocumentTask(project, number(parentId, "parentLegacyUniqueId"));
		if (parentId != null && parent == null) throw new IOException("task.move references an unknown parent");
		// MPO snapshots already retain the outline below a linked subproject.  The
		// child document is deliberately opened later by ProjectFactory, so replaying
		// a historical move here would try to validate against a not-yet-loaded owner.
		if (parent instanceof SubProj subproject && subproject.getSubproject() == null)
			return;
		com.microproject.node.Node childNode = project.getTaskModel().search(task);
		com.microproject.node.Node parentNode = parent == null ? null : project.getTaskModel().search(parent);
		if (childNode == null || (parent != null && parentNode == null)) throw new IOException("task.move cannot resolve task hierarchy");
		project.setLocalParent(childNode, parentNode);
	}

	private static void applyDelete(Project project, Map<String, Object> payload) throws IOException {
		Task task = findDocumentTask(project, legacyUniqueId(payload));
		if (task != null) project.removeExternal(task);
	}

	private static void applyCreate(Project project, Map<String, Object> payload) throws IOException {
		long uniqueId = legacyUniqueId(payload);
		Task existing = findDocumentTask(project, uniqueId);
		Task task;
		if (existing != null) {
			task = existing;
		} else {
			task = (Task) project.createLocalTaskNode(null, false).getImpl(); // replayed, not a new user row
			task.setUniqueId(uniqueId);
		}
		applyUpdate(task, payload);
		if (payload.containsKey("parentLegacyUniqueId"))
			applyMove(project, payload);
	}

	private static void applyUpdate(Project project, Map<String, Object> payload) throws IOException {
		Task task = findDocumentTask(project, legacyUniqueId(payload));
		if (task == null) throw new IOException("task.update references an unknown task");
		applyUpdate(task, payload);
	}

	/**
	 * A journal task UID belongs to the file whose operations are replayed, not
	 * the consolidated outline used for display. The owner survives projection
	 * into a master; the task's project is the fallback for structural rows.
	 * An opened child retains its own rows but never a different child's rows.
	 */
	private static Task findDocumentTask(Project project, long uid) throws IOException {
		Task result = null;
		for (var tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task candidate = tasks.next();
			if (candidate.getUniqueId() != uid) continue;
			if (candidate.isInSubproject() && !project.isOpenedAsSubproject()) continue;
			Project owner = candidate.getOwningProject() == null ? candidate.getProject() : candidate.getOwningProject();
			if (owner != project) continue;
			if (result != null && result != candidate)
				throw new IOException("Ambiguous local task identity in MPO operation: " + uid);
			result = candidate;
		}
		return result;
	}

	private static long legacyUniqueId(Map<String, Object> payload) throws IOException {
		Object rawId = payload.get("legacyUniqueId");
		return number(rawId, "legacyUniqueId");
	}

	private static long number(Object rawId, String name) throws IOException {
		if (!(rawId instanceof Number)) throw new IOException("task operation requires " + name);
		long id = ((Number) rawId).longValue();
		// Native POD projects may use zero or negative generated IDs.  The only
		// invalid representation here is a missing/non-numeric value, checked above.
		return id;
	}
	private static long longNumber(Object raw, String name) throws IOException { if (!(raw instanceof Number)) throw new IOException("operation requires " + name); return ((Number) raw).longValue(); }
	private static int intNumber(Object raw, String name) throws IOException { long value = longNumber(raw, name); if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) throw new IOException("Invalid " + name); return (int) value; }
	private static double decimal(Object raw, String name) throws IOException { if (!(raw instanceof Number) || !Double.isFinite(((Number) raw).doubleValue()) || ((Number) raw).doubleValue() < 0D) throw new IOException("Invalid " + name); return ((Number) raw).doubleValue(); }

	private static void applyUpdate(Task task, Map<String, Object> payload) throws IOException {
		Object name = payload.get("name");
		if (name != null) { if (!(name instanceof String)) throw new IOException("Invalid task name"); task.setName((String) name); }
		Object notes = payload.get("notes");
		if (notes != null) { if (!(notes instanceof String)) throw new IOException("Invalid task notes"); task.setNotes((String) notes); }
		Object complete = payload.get("percentComplete");
		if (complete != null) { if (!(complete instanceof Number)) throw new IOException("Invalid task percentComplete"); double value = ((Number) complete).doubleValue(); if (!Double.isFinite(value) || value < 0D || value > 1D) throw new IOException("Invalid task percentComplete"); if (task instanceof NormalTask normalTask && !normalTask.isWbsParent()) normalTask.setImportedPercentComplete(value); else task.setPercentComplete(value); }
	}
}
