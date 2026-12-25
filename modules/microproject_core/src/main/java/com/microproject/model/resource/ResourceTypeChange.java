/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;

import com.microproject.configuration.Settings;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.costing.CostRate;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.transaction.ProjectMutationState;

/**
 * Gives the assignments of a resource the units of its new type, and remembers what the type that was left
 * had, so that going back to it (which is what Undo does) restores the assignments and rates.
 */
final class ResourceTypeChange {
	/** The units of an assignment and the time unit they are read in. */
	private record Units(double value, int unit) {
		static Units of(Assignment assignment) {
			return new Units(assignment.getUnits(), assignment.getRate().getTimeUnit());
		}

		void applyTo(EnterpriseResource resource, Assignment assignment, boolean attached) {
			if (attached) {
				assignment.forceUnits(value);
				assignment.setRateUnit(unit);
			} else assignment.setDetachedResourceTypeUnits(resource, value, unit);
		}
	}

	private record Change(Assignment assignment, Units before, Units after, boolean attached) { }

	private record Left(Rate standardRate, Rate overtimeRate, List<Change> changes) { }

	private final Map<Integer, Left> left = new HashMap<>();


	/** Applies {@code type} to the resource, which still has its old type when this is called. */
	void change(EnterpriseResource resource, int type, Runnable changeType) {
		// Codes, not kinds: a file can hold a type this version does not know.
		int from = resource.getResourceType();
		Rate standardRate = copy(resource.getStandardRate());
		Rate overtimeRate = copy(resource.getOvertimeRate());
		boolean wasLabor = resource.isLabor();
		boolean labor = type == ResourceType.Kind.WORK.code();
		Left remembered = left.get(type);
		var previousChanges = new IdentityHashMap<Assignment, Change>();
		if (remembered != null)
			for (Change change : remembered.changes()) previousChanges.put(change.assignment(), change);
		List<Change> changes = new ArrayList<>();
		for (Object value : resource.getAssignments()) {
			Assignment assignment = (Assignment) value;
			boolean attached = assignment.isOwnedByCurrentTask();
			// A resource clone owns its copied rows directly, not through the source ResourceImpl.
			// Any other one-sided association is inconsistent, not a legitimate detached copy.
			if (assignment.getResource() != resource && !(attached
					&& assignment.getResource() instanceof ResourceImpl wrapper && wrapper.getGlobalResource() == resource))
				throw new IllegalStateException("Resource type conversion found an assignment owned by another resource");
			// The old distribution is meaningful only in its original resource type. Reject
			// before altering the resource or any other assignment, rather than losing actuals,
			// inventing a time distribution, or leaving a historical row partly editable.
			if (assignment.hasHistoricalFlatWork())
				throw new IllegalStateException(Messages.getString("HistoricalFlat.protectedSchedule"));
			if (assignment.getImportedAggregateWork() != null)
				throw new IllegalStateException(Messages.getString("ResourceType.protectedAssignment"));
			if (assignment.hasImportedTimephasedWork())
				throw new IllegalStateException(Messages.getString("ResourceType.protectedAssignment"));
			Units before = Units.of(assignment);
			Change earlier = previousChanges.get(assignment);
			Units after = earlier != null && earlier.after().equals(before) ? earlier.before() : converted(before, wasLabor, labor, assignment.getProject().getDurationDefaults());
			if (!Double.isFinite(after.value()) || after.value() < 0D)
				throw new IllegalArgumentException(Messages.getString("ResourceType.invalidQuantity"));
			changes.add(new Change(assignment, before, after, attached));
		}

		// Preflight is complete; retain the actual model's snapshots in case an unexpected
		// error during application still prevents the entire edit from completing.
		var tasks = new IdentityHashMap<NormalTask, Object>();
		var assignments = new ArrayList<AssignmentState>();
		for (Change change : changes) {
			if (change.before().equals(change.after())) continue;
			Assignment assignment = change.assignment();
			assignments.add(new AssignmentState(assignment, assignment.backupDetail(), assignment.isDirty(), change.attached()));
			if (change.attached() && assignment.getTask() instanceof NormalTask task)
				tasks.computeIfAbsent(task, NormalTask::backupDetail);
		}
		List<RateRow> rates = new ArrayList<>();
		for (int i = 0; i < Settings.NUM_COST_RATES; i++) {
			var table = resource.costRateTables.getCostRateTableIfPresent(i);
			if (table != null) {
				for (Object value : table.getList()) {
					CostRate row = (CostRate) value;
					rates.add(new RateRow(row, RateState.of(row.getStandardRate()), RateState.of(row.getOvertimeRate())));
				}
			}
		}
		var checkpoint = ProjectMutationState.checkpoint();
		Task.withStagedAssignmentDirtyMarks(tasks.keySet(), () -> {
			try {
				changeType.run();
				for (Change change : changes)
					if (!change.before().equals(change.after()))
						change.after().applyTo(resource, change.assignment(), change.attached());
				// A change between work and another type clears the rates, so put back those this type had.
				if (remembered != null && wasLabor != labor) {
					resource.setStandardRate(copy(remembered.standardRate()));
					resource.setOvertimeRate(copy(remembered.overtimeRate()));
				}
			} catch (RuntimeException | Error failure) {
				// Restore the owning type before assignment details and rate units.
				resource.resourceType = from;
				restore(failure, () -> resource.costRateTables.setMaterialResource(resource.isMaterial()));
				for (RateRow row : rates) restore(failure, row::restore);
				tasks.forEach((task, backup) -> restore(failure, () -> task.restoreDetail(resource, backup, true)));
				for (AssignmentState assignment : assignments) restore(failure, assignment::restore);
				restore(failure, () -> ProjectMutationState.rollback(checkpoint));
				throw failure;
			}
			left.remove(type);
			left.put(from, new Left(standardRate, overtimeRate, changes));
			return null;
		});
	}

	private record AssignmentState(Assignment assignment, Object detail, boolean dirty, boolean attached) {
		void restore() {
			assignment.restoreDetail(detail);
			// Detached edits do not publish dirty marks (their task belongs to the source).
			if (attached) assignment.setDirty(dirty);
		}
	}

	private record RateState(Rate rate, double value, int unit) {
		static RateState of(Rate rate) {
			return new RateState(rate, rate.getValue(), rate.getTimeUnit());
		}

		Rate restore() {
			rate.setValue(value);
			rate.setTimeUnit(unit);
			return rate;
		}
	}

	private record RateRow(CostRate row, RateState standard, RateState overtime) {
		void restore() {
			row.setStandardRate(standard.restore());
			row.setOvertimeRate(overtime.restore());
		}
	}

	private static void restore(Throwable failure, Runnable compensation) {
		try { compensation.run(); }
		catch (RuntimeException | Error rollbackFailure) {
			if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
		}
	}

	private static Units converted(Units units, boolean wasLabor, boolean labor, DurationDefaults defaults) {
		boolean perTime = units.unit() != TimeUnit.PERCENT && units.unit() != TimeUnit.NON_TEMPORAL;
		if (labor)
			return wasLabor ? units : new Units(quantity(units, perTime, defaults), TimeUnit.PERCENT);
		// Material and cost resources count units; only a material resource consumes per time, and a cost
		// resource does not.
		return new Units(quantity(units, perTime, defaults), TimeUnit.NON_TEMPORAL);
	}

	/** The number the user sees: a consumption of 5 per day is 5. */
	private static double quantity(Units units, boolean perTime, DurationDefaults defaults) {
		return perTime ? units.value() * Duration.timeUnitFactor(units.unit(), defaults) : units.value();
	}

	private static Rate copy(Rate rate) {
		return new Rate(rate.getValue(), rate.getTimeUnit());
	}
}
