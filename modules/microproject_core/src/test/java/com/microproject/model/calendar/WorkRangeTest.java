/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.util.DateTime;

class WorkRangeTest {
	@Test
	void constructorPreservesOvertimeFlag() throws WorkRangeException {
		assertTrue(new WorkRange(8, 10, true).isOvertime());
		assertFalse(new WorkRange(8, 10, false).isOvertime());
	}

	@Test
	void midnightEndMeansNextMidnightInsteadOfAnInvalidRange() throws WorkRangeException {
		WorkRange range = new WorkRange(WorkingHours.hourTime(23), 0);

		assertEquals(DateTime.hour24(), range.getEnd());
	}

	@Test
	void clonePreservesRangeAndOvertimeWithoutSharingMutableState() throws WorkRangeException {
		WorkRange original = new WorkRange(8, 10, true);
		WorkRange clone = original.clone();

		assertEquals(original.getStart(), clone.getStart());
		assertEquals(original.getEnd(), clone.getEnd());
		assertTrue(clone.isOvertime());
		clone.setOvertime(false);
		assertTrue(original.isOvertime());
	}

	@Test
	void isBeforeRequiresTheWholeRangeToEndFirst() throws WorkRangeException {
		assertTrue(new WorkRange(8, 12).isBefore(new WorkRange(13, 17)));
		assertTrue(new WorkRange(8, 12).isBefore(new WorkRange(12, 13)));
		assertFalse(new WorkRange(8, 12).isBefore(new WorkRange(11, 13)));
		assertFalse(new WorkRange(8, 12).isBefore(new WorkRange(10, 11)));
		assertFalse(new WorkRange(13, 17).isBefore(new WorkRange(8, 12)));
	}

	@Test
	void overlapsDetectsPartialOverlapAndNestingButNotAdjacency() throws WorkRangeException {
		assertTrue(new WorkRange(8, 12).overlaps(new WorkRange(11, 13)));
		assertTrue(new WorkRange(8, 12).overlaps(new WorkRange(10, 11)));
		assertFalse(new WorkRange(8, 12).overlaps(new WorkRange(12, 13)));
		assertFalse(new WorkRange(8, 12).overlaps(new WorkRange(13, 17)));
	}
}
