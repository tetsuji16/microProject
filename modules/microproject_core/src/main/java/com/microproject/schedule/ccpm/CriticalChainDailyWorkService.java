/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePeriodUtilization;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.Task;
import com.microproject.schedule.ConstraintType;

/** Advisory, read-only view of one document and one native-schedule day.
 * Identities, rather than row positions or resource names, survive filtering.
 * Unknown assignments are not evidence of either overload or available capacity. */
public final class CriticalChainDailyWorkService {
	private CriticalChainDailyWorkService() { }

	/** What can be worked on today, what has to be cleared first and what is finished; in display order. */
	public enum Group { TODAY, ADJUST, DONE }
	public enum State {
		ACTIVE, READY, ADJUST, DONE;
		public Group group() {
			return this == DONE ? Group.DONE : this == ADJUST ? Group.ADJUST : Group.TODAY;
		}
	}
	public enum Tier { ACTIVE_CHAIN, LOW_FEEDING_BUFFER, READY_CHAIN, ORDINARY }
	public enum Reason {
		UNASSIGNED(false), UNKNOWN_CAPACITY(false), FINISH_LINK(false), FORECAST_LEAD(false),
		PREDECESSOR(true), LAG(true), FUTURE_START(true), CONSTRAINT(true),
		NONWORKING(true), RESOURCE_CLOSED(true), OVER_CAPACITY(true), INACTIVE(true), MISSING_FINISH(true), AMBIGUOUS_TASK_ID(true);
		private final boolean blocks;
		Reason(boolean blocks) { this.blocks = blocks; }
		public boolean blocks() { return blocks; }
	}
	public record Assignee(long id, String name) { }
	public record Row(long taskId, String name, List<Assignee> assignees, State state, Tier tier,
		List<Reason> reasons, int priority, Long fixedFinish) {
		public Row {
			assignees = List.copyOf(assignees);
			reasons = List.copyOf(reasons);
		}
		/** Ready work whose capacity or lead is not confirmed: a start candidate only. */
		public boolean provisional() {
			return state == State.READY && (reasons.contains(Reason.UNASSIGNED)
					|| reasons.contains(Reason.UNKNOWN_CAPACITY) || reasons.contains(Reason.FORECAST_LEAD));
		}
	}
	public record Snapshot(LocalDate day, List<Row> rows) {
		public Snapshot { rows = List.copyOf(rows); }
	}
	public static final Comparator<Row> ORDER = Comparator.comparing(Row::tier)
		.thenComparing(Comparator.comparingInt(Row::priority).reversed())
		.thenComparing(Row::fixedFinish, Comparator.nullsLast(Comparator.naturalOrder()))
		.thenComparingLong(Row::taskId);

	public static Snapshot capture(Project project) {
		Objects.requireNonNull(project);
		var current = CriticalChainManagementSnapshot.current(project);
		return capture(project, current != null ? current
			: CriticalChainManagementSnapshot.capture(project, new CriticalChainService()));
	}

	/** For a caller that already holds the analysis of the same document state. */
	public static Snapshot capture(Project project, CriticalChainManagementSnapshot snapshot) {
		long asOf = project.isStatusDateSet() ? project.getStatusDate() : project.context().today();
		LocalDate day = Instant.ofEpochMilli(asOf).atZone(ZoneOffset.UTC).toLocalDate();
		long start = day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
		long end = day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
		var usage = new IdentityHashMap<Resource, ResourcePeriodUtilization.Usage>();
		var rows = new ArrayList<Row>();
		var tasks = new ArrayList<NormalTask>();
		var visited = java.util.Collections.newSetFromMap(new IdentityHashMap<Task, Boolean>());
		var byId = new java.util.HashMap<Long, Integer>();
		for (Task entry : ProjectHierarchyQueries.outline(project)) {
			if (!(entry instanceof NormalTask task) || task.isSummary() || task.isSubproject() || task.isExternal()
				|| (task.getOwningProject() != null && task.getOwningProject() != project)) continue;
			if (visited.add(task)) {
				tasks.add(task);
				byId.merge(task.getUniqueId(), 1, Integer::sum);
			}
		}
		for (NormalTask task : tasks) {
			var reasons = EnumSet.noneOf(Reason.class);
			boolean unique = byId.get(task.getUniqueId()) == 1;
			if (!unique) reasons.add(Reason.AMBIGUOUS_TASK_ID);
			var owners = new LinkedHashMap<Long, Assignee>();
			boolean done = beforeEnd(task.getActualFinish(), end);
			boolean active = beforeEnd(task.getActualStart(), end);
			for (Object item : task.getAssignments()) {
				if (!(item instanceof Assignment a) || a.isDefault() || a.getResource() == null
					|| !a.getResource().isLabor()) continue;
				Resource r = a.getResource();
				owners.putIfAbsent(r.getUniqueId(), new Assignee(r.getUniqueId(), Objects.toString(r.getName(), "")));
				if (done) continue;
				if (!(a.getUnits() > 0D)) {
					reasons.add(Reason.UNKNOWN_CAPACITY);
					continue;
				}
				var assignmentCalendar = a.getEffectiveWorkCalendar();
				if (assignmentCalendar != null && assignmentCalendar.compare(end, start, false) == 0)
					reasons.add(Reason.RESOURCE_CLOSED);
				switch (usage.computeIfAbsent(r, key -> new ResourcePeriodUtilization(key).period(start, end)).state()) {
					case CLOSED, BOOKED_CLOSED -> reasons.add(Reason.RESOURCE_CLOSED);
					case OVER -> reasons.add(Reason.OVER_CAPACITY);
					case UNKNOWN -> reasons.add(Reason.UNKNOWN_CAPACITY);
					default -> { }
				}
			}
			if (!done) {
				if (task.getActualFinish() == 0L && (task.getPercentComplete() >= 1D ||
					(active && !task.isMilestone() && Duration.millis(task.getRemainingDuration()) <= 0L))) reasons.add(Reason.MISSING_FINISH);
				if (owners.isEmpty()) reasons.add(Reason.UNASSIGNED);
				if (task.isInactiveTask()) reasons.add(Reason.INACTIVE);
				var calendar = task.getEffectiveWorkCalendar();
				if (calendar != null && calendar.compare(end, start, false) == 0) reasons.add(Reason.NONWORKING);
				if (!active && task.getStart() >= end) reasons.add(Reason.FUTURE_START);
				checkConstraint(task, start, end, active, reasons);
				checkPredecessors(task, end, active, reasons);
			}
			var facts = snapshot.row(task.getUniqueId());
			State state = done ? State.DONE : reasons.stream().anyMatch(Reason::blocks) ? State.ADJUST
				: active ? State.ACTIVE : State.READY;
			Tier tier = !unique ? Tier.ORDINARY : active && facts.criticalChain() ? Tier.ACTIVE_CHAIN
				: facts.mergeBufferMillis() != null && facts.mergeBufferMillis() > 0 && facts.mergeBufferRemainingMillis() != null
					&& facts.mergeBufferRemainingMillis() <= facts.mergeBufferMillis() / 3 ? Tier.LOW_FEEDING_BUFFER
				: facts.criticalChain() ? Tier.READY_CHAIN : Tier.ORDINARY;
			rows.add(new Row(task.getUniqueId(), Objects.toString(task.getName(), ""), List.copyOf(owners.values()),
				state, tier, List.copyOf(reasons), task.getPriority(), unique ? facts.fixedFinishMillis() : null));
		}
		rows.sort(ORDER);
		return new Snapshot(day, rows);
	}

	private static boolean beforeEnd(long value, long end) { return value != 0L && value < end; }

	private static void checkConstraint(NormalTask task, long start, long end, boolean active, EnumSet<Reason> reasons) {
		long date = task.getConstraintDate();
		ConstraintType.Kind kind = task.getConstraintTypeKind();
		if (date == 0 || kind == null) return;
		boolean violation = switch (kind) {
			case MSO -> !active && (date < start || date >= end);
			case SNET -> !active && date >= end;
			case SNLT -> !active && date < start;
			case FNLT, MFO -> date < start;
			default -> false;
		};
		if (violation) reasons.add(Reason.CONSTRAINT);
	}

	private static void checkPredecessors(NormalTask task, long end, boolean active, EnumSet<Reason> reasons) {
		for (Object item : task.getPredecessorList()) {
			if (!(item instanceof Dependency link) || link.isDisabled() || !(link.getPredecessor() instanceof Task pred)
				|| pred.isInactiveTask()) continue;
			var kind = link.getDependencyKind();
			long actual = kind.predecessorUsesFinish() ? pred.getActualFinish() : pred.getActualStart();
			long anchor = beforeEnd(actual, end) ? actual : kind.predecessorUsesFinish() ? pred.getEnd() : pred.getStart();
			if (kind.successorUsesFinish()) {
				// FF and SF restrict completion, not permission to start work today.
				if (!beforeEnd(actual, end) || link.calcForwardDependencyBoundary(actual, actual, false) >= end)
					reasons.add(Reason.FINISH_LINK);
				continue;
			}
			if (active) continue; // A start gate does not undo an observed start.
			boolean lead = Duration.millis(link.getLeadValue()) < 0L;
			if (anchor == 0L || !lead && !beforeEnd(actual, end)) {
				reasons.add(Reason.PREDECESSOR);
				continue;
			}
			if (lead && !beforeEnd(actual, end)) reasons.add(Reason.FORECAST_LEAD);
			long boundary = link.calcForwardDependencyBoundary(anchor, anchor, !task.isMilestone());
			if (task.getEffectiveWorkCalendar() != null && !task.isMilestone())
				boundary = task.getEffectiveWorkCalendar().adjustInsideCalendar(boundary, false);
			if (boundary >= end) reasons.add(Reason.LAG);
		}
	}
}
