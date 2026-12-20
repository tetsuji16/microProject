/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.time.LocalDateTime;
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
	private record ActualDates(LocalDateTime start, LocalDateTime finish, LocalDateTime plannedStart, Number progress) {}
	private final Map<com.microproject.model.task.Task, ActualDates> actualDates = new IdentityHashMap<>();

	void restoreActualDates(com.microproject.exchange.serialize.MSPDISerializer serializer) {
		actualDates.forEach((model, dates) -> {
			var target = serializer.exportedTask(model);
			if (target == null || target.getPercentageComplete() == null || dates.progress() == null
					|| dates.progress().doubleValue() != target.getPercentageComplete().doubleValue()
					|| !java.util.Objects.equals(dates.plannedStart(), target.getStart())) return;
			if (target.getActualStart() == null) target.setActualStart(dates.start());
			if (target.getActualFinish() == null) target.setActualFinish(dates.finish());
		});
	}

	private record TaskWork(boolean placeholder, long modelWork, org.mpxj.Duration work, org.mpxj.Duration actual,
			org.mpxj.Duration remaining) {}
	private final Map<Assignment, TaskWork> unassignedWork = new IdentityHashMap<>();

	/** Only suppress the exact placeholder created at import, while its work is unchanged. */
	public static void capturePlaceholders(Project project, org.mpxj.ProjectFile source) {
		var state = project.getOrCreateTransientDocumentState(MppAssignmentFields.class, MppAssignmentFields::new);
		if (source.getTasks().size() > 1 && source.getTaskByUniqueID(0) != null) {
			project.getOrCreateTransientDocumentState(MppSummary.class, () -> new MppSummary(source.getTaskByUniqueID(0).getName()));
		}
		if (source.getTasks().size() == 1 && source.getTaskByUniqueID(0) != null) {
			state.summary = project.findByUniqueId(0);
		}
		for (var task : source.getTasks()) {
			if (task.getUniqueID() != null && (task.getActualStart() != null || task.getActualFinish() != null)
					&& project.findByUniqueId(task.getUniqueID()) instanceof com.microproject.model.task.NormalTask tracked) {
				state.actualDates.put(tracked, new ActualDates(task.getActualStart(), task.getActualFinish(),
					task.getStart(), task.getPercentageComplete()));
			}
			if (task.getUniqueID() != null && task.getResourceAssignments().stream().allMatch(a -> a.getResourceUniqueID() == null
					|| a.getResourceUniqueID() <= 0)
					&& project.findByUniqueId(task.getUniqueID()) instanceof com.microproject.model.task.NormalTask model) {
				for (Object item : model.getAssignments()) {
					if (item instanceof Assignment assignment && assignment.isDefault()) {
						long work = assignment.getWork(null);
						state.unassignedWork.put(assignment, new TaskWork(task.getResourceAssignments().isEmpty(), work, task.getWork(),
							task.getActualWork(), task.getRemainingWork()));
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

	// Project can store eight hours on the unassigned row and zero hours on its task.
	void restoreTaskWork(Assignment source, ResourceAssignment target) {
		var saved = unassignedWork.get(source);
		var task = target.getTask();
		if (saved == null || !source.isDefault() || source.getWork(null) != saved.modelWork()
				|| source.getActualWork(null) != 0 || source.getImportedAggregateWork() != null
				|| task == null || task.getResourceAssignments().size() != 1) return;
		task.setWork(saved.work());
		task.setActualWork(saved.actual());
		task.setRemainingWork(saved.remaining());
	}

	boolean unchangedPlaceholder(Assignment source) {
		var saved = unassignedWork.get(source);
		return saved != null && saved.placeholder() && source.isDefault() && saved.modelWork() == source.getWork(null)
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
