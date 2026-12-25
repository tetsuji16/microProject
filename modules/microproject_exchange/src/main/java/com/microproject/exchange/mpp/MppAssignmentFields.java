/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.mpxj.AssignmentField;
import org.mpxj.ResourceAssignment;
import org.mpxj.TimephasedWork;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Project;

/** Keeps MPP-only custom values with the imported assignment while its document is open. */
public final class MppAssignmentFields {
	private record Profile(Integer uid, LocalDateTime start, LocalDateTime finish, LocalDateTime stop,
			LocalDateTime resume, List<TimephasedWork> actual, List<TimephasedWork> remaining, Mpp14Overtime overtime) {}
	private record Schedule(long start, long end, long work, long actual, double units, Object contour,
			long overtime, boolean imported, Object resource, long taskStart, long taskEnd, List<?> splits) {
		static Schedule of(Assignment a) {
			return new Schedule(a.getStart(), a.getEnd(), a.getWork(null), a.getActualWork(null), a.getUnits(),
				a.getWorkContourTypeKind(), a.getDetail().getOvertimeWork(), a.hasImportedTimephasedWork(), a.getResource(), a.getTask().getStart(), a.getTask().getEnd(),
				a.getTask() instanceof com.microproject.model.task.NormalTask task ? List.copyOf(task.getTaskSplitIntervals()) : List.of());
		}
	}
	private final Map<Assignment, Profile> profiles = new IdentityHashMap<>();
	private final Map<Assignment, Schedule> schedules = new IdentityHashMap<>();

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
		state.profiles.keySet().forEach(a -> state.schedules.put(a, Schedule.of(a)));
		if (source.getTasks().size() > 1 && source.getTaskByUniqueID(0) != null) {
			project.getOrCreateTransientDocumentState(MppSummary.class, () -> new MppSummary(source.getTaskByUniqueID(0).getName(), source.getTaskByUniqueID(0).getCreateDate()));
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
		var actual = source.getRawTimephasedActualRegularWork();
		var remaining = source.getRawTimephasedRemainingRegularWork();
		boolean binary = Integer.valueOf(14).equals(source.getParentFile().getProjectProperties().getMppFileType());
		if (binary || source.getOvertimeWork() != null || !actual.isEmpty() || !remaining.isEmpty()) {
			var state = project.getOrCreateTransientDocumentState(MppAssignmentFields.class, MppAssignmentFields::new);
			state.profiles.put(assignment, new Profile(source.getUniqueID(), source.getStart(), source.getFinish(),
				source.getStop(), source.getResume(), actual.stream().map(TimephasedWork::new).toList(),
				remaining.stream().map(TimephasedWork::new).toList(), Mpp14Overtime.capture(source)));
		}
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

	/** A new gap in remaining work must not flatten previously recorded actuals. */
	Mpp14Overtime prepareSplit(Assignment assignment, ResourceAssignment target) {
		var before = schedules.get(assignment);
		if (before == null || !(assignment.getTask() instanceof com.microproject.model.task.NormalTask task)
				|| task.getTaskSplitIntervals().isEmpty()) return null;
		var now = Schedule.of(assignment);
		if (before.start() != now.start() || before.work() != now.work() || before.actual() != now.actual()
				|| before.resource() != now.resource() || before.overtime() != now.overtime()
				|| before.units() != now.units() || before.contour() != now.contour()) return null;
		var profile = profiles.get(assignment);
		if (!profile.actual().isEmpty()) target.set(AssignmentField.RAW_TIMEPHASED_ACTUAL_REGULAR_WORK, profile.actual());
		if (!profile.remaining().isEmpty()) target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, profile.remaining());
		return profile.overtime();
	}

	boolean unchangedProfile(Assignment assignment) {
		return profiles.containsKey(assignment) && Schedule.of(assignment).equals(schedules.get(assignment));
	}

	void apply(Assignment assignment, ResourceAssignment target) {
		var profile = profiles.get(assignment);
		if (profile != null && unchangedProfile(assignment)) {
			if (profile.overtime() != null) profile.overtime().restore(target);
			Mpp14SourceData.bind(assignment.getProject(), profile.uid(), target);
			if (!Mpp14SourceData.assignmentFields(target).isEmpty() || !profile.remaining().isEmpty() || !profile.actual().isEmpty()) {
				target.setStart(profile.start());
				target.setFinish(profile.finish());
				target.setStop(profile.stop());
				target.setResume(profile.resume());
				target.set(AssignmentField.RAW_TIMEPHASED_ACTUAL_REGULAR_WORK, profile.actual());
				target.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, profile.remaining());
			}
		}
		Fields saved = fields.get(assignment);
		if (saved == null || target == null) return;
		saved.text().forEach(target::setText);
		for (int i = 1; i <= 20; i++) {
			if ((saved.flags() & (1 << i)) != 0) target.setFlag(i, true);
		}
	}
}
