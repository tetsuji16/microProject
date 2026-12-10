/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import java.util.Iterator;
import java.util.Objects;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** The structural minimum for a new CCPM plan, independent of leveling or buffer results. */
public final class CriticalChainPlanEligibility {
	private CriticalChainPlanEligibility() {
	}

	/**
	 * Includes owned tasks attached directly by core callers and any resolved child
	 * tasks that the project's outline exposes. Row placeholders and the projected
	 * project summary are not tasks in either of those sources. Resource availability,
	 * scheduling mode, milestone duration and criticality are not prerequisites.
	 */
	public static boolean hasTasks(Project project) {
		Objects.requireNonNull(project, "project");
		for (Task task : project.getTaskList()) {
			if (isRealLeaf(task)) return true;
		}
		for (Iterator<Task> outline = project.getTaskOutlineIterator(); outline.hasNext();) {
			if (isRealLeaf(outline.next())) return true;
		}
		return false;
	}

	private static boolean isRealLeaf(Task task) {
		return !task.isSummary() && !task.isExternal() && !task.isSubproject();
	}
}
