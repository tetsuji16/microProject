/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.privacy;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/**
 * Non-destructive, document-scoped presentation state for screenshot sharing.
 * This deliberately does not alter MSP-compatible project data or view filters.
 */
public final class PrivacyDisplayMode {
	// The state itself is owned by Project and cleared on dispose. This weak index
	// only supports the legacy resource-only lookup across masked documents.
	private static final List<WeakReference<Project>> MASKED_DOCUMENTS = new ArrayList<>();

	private PrivacyDisplayMode() {
	}

	public static boolean isMasked(Project project) {
		return project != null && state(project) != null;
	}

	public static boolean toggle(Project project) {
		if (project == null) return false;
		synchronized (project) {
			boolean masked = state(project) == null;
			if (masked)
				project.getOrCreateTransientDocumentState(State.class, () -> new State(project));
			else
				project.removeTransientDocumentState(State.class);
			synchronized (MASKED_DOCUMENTS) {
				MASKED_DOCUMENTS.removeIf(ref -> {
					Project existing = ref.get();
					return existing == null || existing == project;
				});
				if (masked) MASKED_DOCUMENTS.add(new WeakReference<>(project));
			}
			return masked;
		}
	}

	public static String taskName(Task task) {
		return task == null ? null : taskName(task.getProject(), task);
	}

	/** The mask follows the displayed document, including tasks from a different project. */
	public static String taskName(Project viewed, Task task) {
		if (task == null) return null;
		return taskName(viewed, task.getUniqueId(), task.getName());
	}

	/** Projects an immutable row in the same viewed-document mask as its live counterpart. */
	public static String taskName(Project viewed, long id, String original) {
		State state = state(viewed);
		return state == null ? original : state.taskNames.getOrDefault(id, "Task " + id);
	}

	public static String projectName(Project project) {
		State state = state(project);
		return state == null ? project == null ? null : project.getName() : "Project 01";
	}

	public static String resourceName(Project project, Resource resource) {
		if (resource == null) return null;
		return resourceName(project, resource.getUniqueId(), resource.getName());
	}

	/** Projects an immutable row in the same viewed-document mask as its live counterpart. */
	public static String resourceName(Project project, long id, String original) {
		State state = state(project);
		return state == null ? original : state.resourceNames.getOrDefault(id, "Resource " + id);
	}

	/** Resolves a resource in any currently open document without changing its name. */
	public static String resourceName(Resource resource) {
		if (resource == null) return null;
		List<WeakReference<Project>> documents;
		synchronized (MASKED_DOCUMENTS) {
			MASKED_DOCUMENTS.removeIf(ref -> ref.get() == null);
			documents = List.copyOf(MASKED_DOCUMENTS);
		}
		// Do not hold the index lock while acquiring a project's state monitor.
		for (WeakReference<Project> ref : documents) {
			State state = state(ref.get());
			if (state == null) continue; // disposed or unmasked since snapshot
			String masked = state.resourceObjects.get(resource);
			if (masked != null) return masked;
		}
		return resource.getName();
	}

	/** One resource label from a captured plan. A stale or unknown label must fail
	 * closed rather than treating an unmatched string as safe to display. */
	public static String resourceLabel(Project project, String label) {
		State state = state(project);
		if (state == null || label == null || label.isBlank()) return label;
		String originalAlias = state.resourceNamesByOriginal.get(label);
		if (originalAlias != null) return originalAlias;
		if (project.getResourcePool() != null) {
			for (Resource resource : project.getResourcePool().getResourceList())
				if (resource != null && label.equals(resource.getName())) return resourceName(project, resource);
		}
		return com.microproject.ui.dialog.UsabilityStrings.text("common.resource");
	}

	/** Masks a comma-separated resource-name field without changing its value in the model. */
	public static String resourceNames(Project project, String value) {
		State state = state(project);
		if (state == null || value == null || value.isBlank()) return value;
		String result = value;
		for (Map.Entry<String, String> entry : state.resourceNamesByOriginal.entrySet()) {
			result = result.replace(entry.getKey(), entry.getValue());
		}
		return result;
	}

	/** Applies privacy masking to Gantt bar annotations in both screen and print renderers. */
	public static String annotationText(Task task, String fieldId, String value) {
		if (task == null || !isMasked(task.getProject())) return value;
		if ("Field.name".equals(fieldId)) return taskName(task);
		if ("Field.resourceNames".equals(fieldId)) return resourceNames(task.getProject(), value);
		return value;
	}

	private static State state(Project project) {
		return project == null ? null : project.findTransientDocumentState(State.class);
	}

	private static final class State {
		private final Map<Long, String> taskNames = new LinkedHashMap<>();
		private final Map<Long, String> resourceNames = new LinkedHashMap<>();
		private final Map<Resource, String> resourceObjects = new java.util.IdentityHashMap<>();
		private final Map<String, String> resourceNamesByOriginal = new LinkedHashMap<>();

		private State(Project project) {
			int taskNumber = 1;
			for (Task task : project.getTaskList()) {
				if (task != null) taskNames.put(task.getUniqueId(), String.format("Task %02d", taskNumber++));
			}
			int resourceNumber = 1;
			if (project.getResourcePool() != null) {
				for (Resource resource : project.getResourcePool().getResourceList()) {
					if (resource == null) continue;
					String masked = String.format("Resource %02d", resourceNumber++);
					resourceNames.put(resource.getUniqueId(), masked);
					resourceObjects.put(resource, masked);
					if (resource.getName() != null && !resource.getName().isBlank())
						resourceNamesByOriginal.put(resource.getName(), masked);
				}
			}
		}
	}
}
