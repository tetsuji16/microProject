/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.field;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import com.microproject.datatype.Duration;
import com.microproject.datatype.Money;
import com.microproject.datatype.Work;

class SummaryFieldValueTest {
	@Test
	void preservesNarrowingTruncationAndSpecialValues() {
		assertEquals((byte) 12, SummaryFieldValue.materialize(12.75, Byte.class));
		assertEquals((short) -34, SummaryFieldValue.materialize(-34.75, Short.class));
		assertEquals((byte) -128, SummaryFieldValue.materialize(128.5, Byte.class));
		assertEquals(-12, SummaryFieldValue.materialize(-12.75, Integer.class));
		assertEquals(12L, SummaryFieldValue.materialize(12.75, Long.class));
		assertEquals(12.75f, SummaryFieldValue.materialize(12.75, Float.class));
		Double value = Double.valueOf(12.75);
		assertSame(value, SummaryFieldValue.materialize(value, Double.class));
		assertEquals(false, SummaryFieldValue.materialize(-0.0, Boolean.class));
		assertEquals(true, SummaryFieldValue.materialize(Double.NaN, Boolean.class));
		assertEquals(Integer.MAX_VALUE, SummaryFieldValue.materialize(Double.POSITIVE_INFINITY, Integer.class));
		assertEquals(0, SummaryFieldValue.materialize(Double.NaN, Integer.class));
	}

	@Test
	void preservesExactDomainFactoriesAndNullContract() {
		assertEquals(Money.getInstance(12.75), SummaryFieldValue.materialize(12.75, Money.class));
		long elapsed = Duration.setAsElapsedHours(3600000L);
		assertEquals((long) (double) elapsed, ((Duration) SummaryFieldValue.materialize((double) elapsed, Duration.class)).getEncodedMillis());
		assertEquals((long) (double) elapsed, ((Work) SummaryFieldValue.materialize((double) elapsed, Work.class)).getEncodedMillis());
		assertEquals(0L, ((Duration) SummaryFieldValue.materialize(null, Duration.class)).getEncodedMillis());
		assertEquals(0L, ((Work) SummaryFieldValue.materialize(null, Work.class)).getEncodedMillis());
		assertNull(SummaryFieldValue.materialize(null, Double.class));
		for (Class<?> type : new Class<?>[]{Boolean.class, Byte.class, Short.class, Integer.class, Long.class, Float.class, Money.class})
			assertThrows(NullPointerException.class, () -> SummaryFieldValue.materialize(null, type));
		assertThrows(NumberFormatException.class, () -> SummaryFieldValue.materialize(Double.NaN, Money.class));
		for (Class<?> type : new Class<?>[]{null, int.class, String.class})
			assertThrows(IllegalArgumentException.class, () -> SummaryFieldValue.materialize(1.0, type));
	}
}
