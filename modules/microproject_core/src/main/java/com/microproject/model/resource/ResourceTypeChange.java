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

	private record Left(RateRow currentRate, List<Change> changes) { }

	private final Map<Integer, Left> left = new HashMap<>();


	/** Applies {@code type} to the resource, which still has its old type when this is called. */
	void change(EnterpriseResource resource, int type, Runnable changeType) {
		// Codes, not kinds: a file can hold a type this version does not know.
		int from = resource.getResourceType();
		boolean wasLabor = resource.isLabor();
		boolean labor = type == ResourceType.Kind.WORK.code() || type == ResourceType.Kind.MACHINE.code();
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
		List<RateEdit> rateEdits = new ArrayList<>();
		boolean material = type == ResourceType.Kind.MATERIAL.code();
		boolean cost = type == ResourceType.Kind.COST.code();
		boolean fixedBoundary = material || cost || resource.isMaterial() || resource.isCost();
		var current = (CostRate) resource.costRateTables.getCostRateTableIfPresent(0).findCurrent();
		RateRow currentRate = new RateRow(current, current.captureRates());
		for (int i = 0; i < Settings.NUM_COST_RATES; i++) {
			var table = resource.costRateTables.getCostRateTableIfPresent(i);
			if (table != null) {
				for (Object value : table.getList()) {
					CostRate row = (CostRate) value;
					var raw = row.captureRates();
					rates.add(new RateRow(row, raw));
					Rate standard = raw.standardCopy(), overtime = raw.overtimeCopy();
					// The old scalar reset is defined for valid rates, not for a malformed
					// historical material row that still needs an explicit clear/correction.
					if (resource.isMaterial() && (!Double.isFinite(standard.getValue())
						|| overtime.getValue() != 0D || standard.getValue() != 0D && !standard.isNonTemporal()))
						throw new IllegalArgumentException(Messages.getString("ResourceType.incompatibleRateTable"));
					int targetUnit = labor ? TimeUnit.HOURS : TimeUnit.NON_TEMPORAL;
					if (row == current && wasLabor != labor) {
						// Preserve the existing scalar conversion/Undo contract. Other
						// dated rows are not scalar defaults, and must never be silently reset.
						RateRow old = remembered == null ? null : remembered.currentRate();
						standard = old != null && old.row() == row ? old.checkpoint().standardCopy()
							: new Rate(0D, targetUnit);
						overtime = old != null && old.row() == row ? old.checkpoint().overtimeCopy()
							: new Rate(0D, targetUnit);
					}
					if (fixedBoundary) {
						if (!Double.isFinite(standard.getValue()) || !Double.isFinite(overtime.getValue())
							|| material && overtime.getValue() != 0D
							|| (material || cost) && (standard.getValue() != 0D && !standard.isNonTemporal()
								|| overtime.getValue() != 0D && !overtime.isNonTemporal())
							|| labor && (standard.getValue() != 0D && standard.isNonTemporal()
								|| overtime.getValue() != 0D && overtime.isNonTemporal()))
							throw new IllegalArgumentException(Messages.getString("ResourceType.incompatibleRateTable"));
						// A zero is representable in either context. A nonzero compatible
						// fixed price is preserved; no working-hour factor is guessed.
						if (standard.getValue() == 0D) standard = new Rate(0D, targetUnit);
						if (overtime.getValue() == 0D) overtime = new Rate(0D, targetUnit);
					} else if (!labor) {
						// Unknown legacy nonlabor type codes keep their original nonzero rates.
						if (standard.getValue() == 0D) standard = new Rate(0D, targetUnit);
						if (overtime.getValue() == 0D) overtime = new Rate(0D, targetUnit);
					}
					// The fixed-rate context changes zero-rate units, so reapply canonical values
					// even when the old value was already the desired zero for a COST target.
					if (fixedBoundary || !standard.equals(raw.standardCopy()) || !overtime.equals(raw.overtimeCopy()))
						rateEdits.add(new RateEdit(row, standard, overtime));
				}
			}
		}
		var checkpoint = ProjectMutationState.checkpoint();
		Task.withStagedAssignmentDirtyMarks(tasks.keySet(), () -> {
			try {
				changeType.run();
				for (RateEdit edit : rateEdits) edit.apply();
				for (Change change : changes)
					if (!change.before().equals(change.after()))
						change.after().applyTo(resource, change.assignment(), change.attached());
			} catch (RuntimeException | Error failure) {
				// Restore the owning type before assignment details and rate units.
				resource.resourceType = from;
				restore(failure, () -> resource.costRateTables.setRateContext(resource.isMaterial(), resource.isCost()));
				for (RateRow row : rates) restore(failure, row::restore);
				tasks.forEach((task, backup) -> restore(failure, () -> task.restoreDetail(resource, backup, true)));
				for (AssignmentState assignment : assignments) restore(failure, assignment::restore);
				restore(failure, () -> ProjectMutationState.rollback(checkpoint));
				throw failure;
			}
			left.remove(type);
			left.put(from, new Left(currentRate, changes));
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

	private record RateRow(CostRate row, CostRate.RateCheckpoint checkpoint) {
		void restore() { row.restoreRates(checkpoint); }
	}

	private record RateEdit(CostRate row, Rate standard, Rate overtime) {
		void apply() {
			row.setStandardRate(standard);
			row.setOvertimeRate(overtime);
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
}
