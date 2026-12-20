/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

import org.mpxj.ResourceAssignment;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Project;

/** Keeps MPP-only custom values with the imported assignment while its document is open. */
public final class MppAssignmentFields {
	private record Fields(Map<Integer, String> text, int flags) {}
	private final Map<Assignment, Fields> fields = new IdentityHashMap<>();

	private com.microproject.model.task.Task summary;
	private final Map<Assignment, Long> placeholders = new IdentityHashMap<>();

	/** Only suppress the exact placeholder created at import, while its work is unchanged. */
	public static void capturePlaceholders(Project project, org.mpxj.ProjectFile source) {
		var state = project.getOrCreateTransientDocumentState(MppAssignmentFields.class, MppAssignmentFields::new);
		if (source.getTasks().size() == 1 && source.getTaskByUniqueID(0) != null) {
			state.summary = project.findByUniqueId(0);
		}
		for (var task : source.getTasks()) {
			if (task.getUniqueID() != null && task.getResourceAssignments().isEmpty()
					&& project.findByUniqueId(task.getUniqueID()) instanceof com.microproject.model.task.NormalTask model) {
				for (Object item : model.getAssignments()) {
					if (item instanceof Assignment assignment && assignment.isDefault()) {
						state.placeholders.put(assignment, assignment.getWork(null));
					}
				}
			}
		}
	}

	void restoreSummary(Project project, org.mpxj.ProjectFile data) {
		if (summary != null && project.findByUniqueId(0) == summary && data.getTasks().size() == 1
				&& data.getResourceAssignments().isEmpty()) {
			var row = data.getTasks().getFirst();
			row.setUniqueID(0);
			row.setID(0);
			row.setOutlineLevel(0);
		}
	}

	boolean unchangedPlaceholder(Assignment source) {
		Long work = placeholders.get(source);
		return work != null && source.isDefault() && work == source.getWork(null)
			&& source.getImportedAggregateWork() == null && source.getActualWork(null) == 0
			&& java.util.stream.IntStream.rangeClosed(0, 10)
				.allMatch(slot -> source.getBaselineAssignment(slot, false) == null);
	}

	private MppAssignmentFields() {
	}

	public static void capture(Project project, Assignment assignment, ResourceAssignment source) {
		Map<Integer, String> text = new HashMap<>();
		int flags = 0;
		for (int i = 1; i <= 30; i++) {
			String value = source.getText(i);
			if (value != null) text.put(i, value);
			if (i <= 20 && source.getFlag(i)) flags |= 1 << i;
		}
		if (!text.isEmpty() || flags != 0) {
			project.getOrCreateTransientDocumentState(MppAssignmentFields.class, MppAssignmentFields::new)
				.fields.put(assignment, new Fields(text, flags));
		}
	}

	void apply(Assignment assignment, ResourceAssignment target) {
		Fields saved = fields.get(assignment);
		if (saved == null || target == null) return;
		saved.text().forEach(target::setText);
		for (int i = 1; i <= 20; i++) {
			if ((saved.flags() & (1 << i)) != 0) target.setFlag(i, true);
		}
	}
}
