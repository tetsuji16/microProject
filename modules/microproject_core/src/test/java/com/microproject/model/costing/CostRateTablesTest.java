/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.microproject.model.costing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class CostRateTablesTest {
	@Test
	void readingAnAbsentTableDoesNotCreateIt() {
		CostRateTables tables = new CostRateTables();

		assertNull(tables.getCostRateTableIfPresent(CostRateIndex.Kind.B.code()));
		assertNull(tables.getCostRateTableIfPresent(CostRateIndex.Kind.B.code()));
		assertNotNull(tables.getCostRateTable(CostRateIndex.Kind.B.code()));
	}

	@Test
	void clonePreservesNamesWithoutSharingTheMutableArray() {
		CostRateTables tables = new CostRateTables();
		tables.names = new String[] { new String("Custom"), null };

		CostRateTables clone = (CostRateTables) tables.clone();

		assertNotSame(tables.names, clone.names);
		assertArrayEquals(tables.names, clone.names);
		assertSame(tables.names[0], clone.names[0]);
		clone.names[0] = "Changed";
		assertEquals("Custom", tables.names[0]);
	}

	@Test
	void clonedDatedRatesDoNotShareMutableRateObjects() throws Exception {
		var tables = new CostRateTables();
		var row = (CostRate) tables.getCostRateTable(CostRateIndex.Kind.E).newValueObject(2_000_000_000_000L);
		var standard = new com.microproject.datatype.Rate(5D, com.microproject.datatype.TimeUnit.HOURS);
		var overtime = new com.microproject.datatype.Rate(7D, com.microproject.datatype.TimeUnit.HOURS);
		row.setStandardRate(standard); row.setOvertimeRate(overtime);
		var clone = (CostRateTables) tables.clone();
		var copied = (CostRate) clone.getCostRateTable(CostRateIndex.Kind.E).getList().getLast();
		assertNotSame(row, copied);
		assertNotSame(standard, copied.getStandardRate());
		assertNotSame(overtime, copied.getOvertimeRate());
		copied.getStandardRate().setValue(11D);
		copied.getOvertimeRate().setValue(13D);
		assertEquals(5D, row.getStandardRate().getValue());
		assertEquals(7D, row.getOvertimeRate().getValue());
	}

	@Test
	void clonePreservesNullNames() {
		CostRateTables tables = new CostRateTables();
		tables.names = null;
		assertNull(((CostRateTables) tables.clone()).names);
	}
}
