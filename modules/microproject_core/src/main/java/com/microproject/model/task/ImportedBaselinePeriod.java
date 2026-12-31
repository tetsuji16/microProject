/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A baseline amount for one period that a file states on a task or a resource itself. It is kept only to be written
 * back to that owner; it is never added to assignment values, totals or displayed values.
 *
 * @param slot baseline number, 0 to 10
 * @param cost whether the value is a cost in currency units; otherwise it is work in milliseconds
 * @param unit the bucket granularity the file stated, or null when it stated none
 */
public record ImportedBaselinePeriod(int slot, boolean cost, long start, long finish, BigDecimal value,
		Integer unit) {
	public ImportedBaselinePeriod {
		Objects.requireNonNull(value, "value");
		if (slot < 0 || slot > 10 || finish <= start || value.signum() < 0)
			throw new IllegalArgumentException("Invalid baseline period");
	}

	/** The periods with those of one baseline replaced. */
	public static List<ImportedBaselinePeriod> replaceSlot(List<ImportedBaselinePeriod> periods, int slot,
			List<ImportedBaselinePeriod> replacement) {
		List<ImportedBaselinePeriod> result = new ArrayList<>(periods);
		result.removeIf(period -> period.slot() == slot);
		result.addAll(replacement);
		return List.copyOf(result);
	}

	/** The periods of one baseline. */
	public static List<ImportedBaselinePeriod> ofSlot(List<ImportedBaselinePeriod> periods, int slot) {
		return periods.stream().filter(period -> period.slot() == slot).toList();
	}
}
