/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** The tasks temporarily marked while one task is selected; shared by the network and the sheet. */
public final class CcpmTaskMarks {
	private CcpmTaskMarks() { }

	/** In priority order: a task with several relations keeps the first. */
	public enum Kind {
		CONFLICT, MERGE, CHAIN;

		public String label() { return CcpmNavigationStrings.text("mark." + name()); }
	}

	/**
	 * @param chain the critical chain task ids
	 * @param competing tasks competing with the selected one for a resource
	 * @return marks by task id, never including the selected task
	 */
	public static Map<Long,Kind> of(Project project, long selected, Set<Long> chain, Collection<Long> competing) {
		var marks = new LinkedHashMap<Long,Kind>();
		var tasks = TaskNavigationIdentity.unambiguousTasks(project);
		Task task = tasks.get(selected);
		if (task == null) return marks;
		for (Long id : competing) marks.put(id, Kind.CONFLICT);
		// A merge is where a path outside the chain joins it.
		if (chain.contains(selected)) {
			for (Object value : task.getPredecessorList()) {
				if (value instanceof Dependency link && link.getPredecessor() instanceof Task source
						&& !chain.contains(source.getUniqueId()))
					marks.putIfAbsent(source.getUniqueId(), Kind.MERGE);
			}
			for (Long id : chain) marks.putIfAbsent(id, Kind.CHAIN);
		} else {
			for (Object value : task.getSuccessorList()) {
				if (value instanceof Dependency link && link.getSuccessor() instanceof Task target
						&& chain.contains(target.getUniqueId()))
					marks.putIfAbsent(target.getUniqueId(), Kind.MERGE);
			}
		}
		marks.remove(selected);
		marks.keySet().removeIf(id -> !tasks.containsKey(id));
		return marks;
	}
}
