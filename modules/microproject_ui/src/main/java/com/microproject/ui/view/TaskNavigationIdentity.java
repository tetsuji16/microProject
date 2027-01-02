/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** Resolves document-local task IDs without guessing by row, name, or first duplicate. */
public final class TaskNavigationIdentity {
	private TaskNavigationIdentity() { }

	/** What became of a task that an older record froze as an id and a name. */
	public enum Availability { AVAILABLE, RENAMED, DELETED, AMBIGUOUS }

	/** The task is null when it is deleted or ambiguous; a renamed one needs an explicit choice. */
	public record Lookup(long id, String frozenName, Task task, Availability availability) { }

	public static Lookup lookUp(Project project, long id, String frozenName) {
		var ambiguous = new HashSet<Long>();
		Task task = index(project, ambiguous).get(id);
		if (ambiguous.contains(id)) return new Lookup(id, frozenName, null, Availability.AMBIGUOUS);
		var node = task == null ? null : project.getTaskModel().search(task);
		if (node == null || node.getImpl() != task) return new Lookup(id, frozenName, null, Availability.DELETED);
		return new Lookup(id, frozenName, task, Objects.equals(Objects.toString(task.getName(), ""), frozenName)
			? Availability.AVAILABLE : Availability.RENAMED);
	}

	public static Map<Long,Task> unambiguousTasks(Project project) {
		return Map.copyOf(index(project, new HashSet<>()));
	}

	private static Map<Long,Task> index(Project project, Set<Long> ambiguous) {
		if (project == null) return Map.of();
		var byId = new LinkedHashMap<Long,Task>();
		var all = Collections.<Task>newSetFromMap(new IdentityHashMap<>());
		all.addAll(project.getTaskList());
		for (var it = project.getTaskOutlineIterator(); it.hasNext();) all.add(it.next());
		for (Task task : all) {
			long id = task.getUniqueId();
			if (byId.putIfAbsent(id, task) != null) ambiguous.add(id);
		}
		for (long id : ambiguous) byId.remove(id);
		byId.values().removeIf(task -> task.getOwningProject() != project);
		return byId;
	}

	public static Task resolve(Project project, long id) {
		Task task = unambiguousTasks(project).get(id);
		if (task == null) return null;
		var node = project.getTaskModel().search(task);
		return node != null && node.getImpl() == task ? task : null;
	}
}
