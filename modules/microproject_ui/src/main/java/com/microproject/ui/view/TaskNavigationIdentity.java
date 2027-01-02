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

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** Resolves document-local task IDs without guessing by row, name, or first duplicate. */
public final class TaskNavigationIdentity {
	private TaskNavigationIdentity() { }

	public static Map<Long,Task> unambiguousTasks(Project project) {
		if (project == null) return Map.of();
		var byId = new LinkedHashMap<Long,Task>();
		var ambiguous = new HashSet<Long>();
		var all = Collections.<Task>newSetFromMap(new IdentityHashMap<>());
		all.addAll(project.getTaskList());
		for (var it = project.getTaskOutlineIterator(); it.hasNext();) all.add(it.next());
		for (Task task : all) {
			long id = task.getUniqueId();
			if (byId.putIfAbsent(id, task) != null) ambiguous.add(id);
		}
		for (long id : ambiguous) byId.remove(id);
		byId.values().removeIf(task -> task.getOwningProject() != project);
		return Map.copyOf(byId);
	}

	public static Task resolve(Project project, long id) {
		Task task = unambiguousTasks(project).get(id);
		if (task == null) return null;
		var node = project.getTaskModel().search(task);
		return node != null && node.getImpl() == task ? task : null;
	}
}
