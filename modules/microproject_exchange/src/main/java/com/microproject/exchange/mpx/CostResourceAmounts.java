/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.mpxj.ResourceAssignment;

import com.microproject.interval.ValueObjectForInterval;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;

/**
 * Keeps the amounts of cost resources that have no rate.  Microsoft Project gives each assignment of a cost
 * resource its own amount; here an amount is price times units, so the cost per use becomes 1 and the units the amount.
 * The cost per use rather than the rate, because only that part of the actual cost follows the progress.  It
 * stays editable and needs nothing more in a saved file.
 */
final class CostResourceAmounts {
	/** An assignment as the file has it, and as it was imported. */
	record Imported(ResourceAssignment source, Assignment target) { }

	private static final double CENT = 0.005D;

	private CostResourceAmounts() {
	}

	/** Returns the assignments whose amounts could not be kept, as "task (resource): cost / actual cost". */
	static List<String> apply(List<Imported> assignments) {
		Map<ResourceImpl, List<Imported>> byResource = new LinkedHashMap<>();
		for (Imported imported : assignments)
			if (imported.target().getResource() instanceof ResourceImpl resource
					&& resource.getResourceTypeKind() == ResourceType.Kind.COST)
				byResource.computeIfAbsent(resource, key -> new ArrayList<>()).add(imported);
		List<String> warnings = new ArrayList<>();
		byResource.forEach((resource, rows) -> {
			if (hasRate(resource) || rows.stream().allMatch(row -> amount(row.source().getCost()) == 0D
					&& amount(row.source().getActualCost()) == 0D))
				return;
			resource.setCostPerUse(1D);
			for (Imported row : rows) keep(row, warnings);
		});
		return warnings;
	}

	private static void keep(Imported row, List<String> warnings) {
		Assignment assignment = row.target();
		double cost = amount(row.source().getCost());
		double actual = amount(row.source().getActualCost());
		// A cost resource has one rate table; another one would be empty.
		assignment.setCostRateIndex(CostRateIndex.Kind.A);
		assignment.forceUnits(cost);
		// The actual cost of a prorated amount is the share of the duration that has passed.
		if (actual > 0D && cost > 0D && Math.abs(assignment.getActualCost(null) - actual) >= CENT)
			assignment.setPercentComplete(Math.min(1D, actual / cost));
		if (Math.abs(assignment.getCost(null) - cost) >= CENT
				|| Math.abs(assignment.getActualCost(null) - actual) >= CENT)
			warnings.add(assignment.getTask().getName() + " (" + assignment.getResource().getName() + "): " + cost
				+ " / " + actual);
	}

	private static boolean hasRate(ResourceImpl resource) {
		for (int table = 0; table < org.mpxj.CostRateTable.MAX_TABLES; table++)
			for (ValueObjectForInterval value : resource.getCostRateTable(table).getList()) {
				CostRate rate = (CostRate) value;
				if (rate.getStandardRate().getValue() != 0D || rate.getCostPerUse() != 0D) return true;
			}
		return false;
	}

	private static double amount(Number value) {
		return value == null ? 0D : value.doubleValue();
	}
}
