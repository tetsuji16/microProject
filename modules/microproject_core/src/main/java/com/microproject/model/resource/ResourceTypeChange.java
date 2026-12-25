/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.microproject.datatype.Duration;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;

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

		void applyTo(Assignment assignment) {
			assignment.forceUnits(value);
			assignment.setRateUnit(unit);
		}
	}

	private record Change(Assignment assignment, Units before, Units after) { }

	private record Left(Rate standardRate, Rate overtimeRate, List<Change> changes) { }

	private final Map<Integer, Left> left = new HashMap<>();

	/** Applies {@code type} to the resource, which still has its old type when this is called. */
	void change(EnterpriseResource resource, int type, Runnable changeType) {
		// Codes, not kinds: a file can hold a type this version does not know.
		int from = resource.getResourceType();
		Rate standardRate = copy(resource.getStandardRate());
		Rate overtimeRate = copy(resource.getOvertimeRate());
		boolean wasLabor = resource.isLabor();
		changeType.run();
		Left remembered = left.remove(type);
		List<Change> changes = new ArrayList<>();
		for (Object value : resource.getAssignments()) {
			Assignment assignment = (Assignment) value;
			Units before = Units.of(assignment);
			Change earlier = remembered == null ? null : remembered.changes().stream()
				.filter(change -> change.assignment() == assignment && change.after().equals(before))
				.findFirst().orElse(null);
			Units after = earlier != null ? earlier.before() : converted(before, wasLabor, resource.isLabor());
			if (!after.equals(before)) after.applyTo(assignment);
			changes.add(new Change(assignment, before, after));
		}
		// A change between work and another type clears the rates, so put back those this type had.
		if (remembered != null && wasLabor != resource.isLabor()) {
			resource.setStandardRate(copy(remembered.standardRate()));
			resource.setOvertimeRate(copy(remembered.overtimeRate()));
		}
		left.put(from, new Left(standardRate, overtimeRate, changes));
	}

	private static Units converted(Units units, boolean wasLabor, boolean labor) {
		boolean perTime = units.unit() != TimeUnit.PERCENT && units.unit() != TimeUnit.NON_TEMPORAL;
		if (labor)
			return wasLabor ? units : new Units(quantity(units, perTime), TimeUnit.PERCENT);
		// Material and cost resources count units; only a material resource consumes per time, and a cost
		// resource does not.
		return new Units(quantity(units, perTime), TimeUnit.NON_TEMPORAL);
	}

	/** The number the user sees: a consumption of 5 per day is 5. */
	private static double quantity(Units units, boolean perTime) {
		return perTime ? units.value() * Duration.timeUnitFactor(units.unit()) : units.value();
	}

	private static Rate copy(Rate rate) {
		return new Rate(rate.getValue(), rate.getTimeUnit());
	}
}
