/*******************************************************************************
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
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class TaskSplitIntervalSetTest {
	@Test
	void mergedCoverageUnionsManualLevelingAndImportedGaps() {
		TaskSplitIntervalSet set = TaskSplitIntervalSet.of(
			List.of(new TaskSplitInterval(0L, 10L)),
			List.of(new TaskSplitInterval(20L, 30L)),
			List.of(new TaskSplitInterval(40L, 50L)));

		assertEquals(List.of(new TaskSplitInterval(0L, 10L), new TaskSplitInterval(20L, 30L),
			new TaskSplitInterval(40L, 50L)), set.intervals());
		assertEquals(30L, set.totalLength());
	}

	@Test
	void overlappingAndAdjacentGapsMergeIntoOneCoverageInterval() {
		TaskSplitIntervalSet set = TaskSplitIntervalSet.of(
			List.of(new TaskSplitInterval(0L, 10L), new TaskSplitInterval(10L, 15L)),
			List.of(new TaskSplitInterval(5L, 12L)));

		assertEquals(List.of(new TaskSplitInterval(0L, 15L)), set.intervals());
		assertEquals(15L, set.totalLength(), "overlapping provenance must not be counted twice");
	}

	@Test
	void provenanceListsAreSortedSoCallerOrderDoesNotChangeTheResult() {
		TaskSplitIntervalSet set = TaskSplitIntervalSet.of(
			List.of(new TaskSplitInterval(40L, 50L), new TaskSplitInterval(0L, 10L)),
			List.of(), List.of());

		assertEquals(List.of(new TaskSplitInterval(0L, 10L), new TaskSplitInterval(40L, 50L)), set.manual());
	}

	@Test
	void coverageRequiresTheSameProvenanceToFullyContainTheCandidate() {
		TaskSplitIntervalSet set = TaskSplitIntervalSet.of(
			List.of(new TaskSplitInterval(0L, 10L)),
			List.of(new TaskSplitInterval(20L, 30L)));

		assertTrue(set.covers(new TaskSplitInterval(2L, 8L), false));
		assertFalse(set.covers(new TaskSplitInterval(2L, 12L), false), "partial overlap is not covered");
		assertFalse(set.covers(new TaskSplitInterval(2L, 8L), true), "a manual gap does not cover a leveling gap");
		assertTrue(set.covers(new TaskSplitInterval(20L, 30L), true));
	}

	@Test
	void addingAGapKeepsProvenanceAndReportsTheNewCoverageLength() {
		TaskSplitIntervalSet current = TaskSplitIntervalSet.of(List.of(new TaskSplitInterval(0L, 10L)),
			List.of());

		TaskSplitIntervalSet updated = current.withInterval(new TaskSplitInterval(20L, 30L), true);

		assertEquals(List.of(new TaskSplitInterval(0L, 10L)), updated.manual());
		assertEquals(List.of(new TaskSplitInterval(20L, 30L)), updated.levelingGenerated());
		assertEquals(20L, updated.totalLength());
		assertEquals(10L, updated.totalLength() - current.totalLength(), "the added gap drives the finish shift");
	}

	@Test
	void addingAGapInsideExistingCoverageDoesNotChangeTheLength() {
		TaskSplitIntervalSet current = TaskSplitIntervalSet.of(
			List.of(new TaskSplitInterval(0L, 10L), new TaskSplitInterval(10L, 20L)), List.of());

		TaskSplitIntervalSet updated = current.withInterval(new TaskSplitInterval(0L, 20L), false);

		assertEquals(current.totalLength(), updated.totalLength());
		assertEquals(3, updated.manual().size(), "the contained gap is recorded without widening coverage");
	}

	@Test
	void removingLevelingCoverageKeepsManualAndImportedGaps() {
		TaskSplitIntervalSet current = TaskSplitIntervalSet.of(
			List.of(new TaskSplitInterval(0L, 10L)),
			List.of(new TaskSplitInterval(20L, 30L)),
			List.of(new TaskSplitInterval(40L, 50L)));

		TaskSplitIntervalSet updated = current.withoutLevelingGenerated();

		assertTrue(updated.levelingGenerated().isEmpty());
		assertEquals(List.of(new TaskSplitInterval(0L, 10L)), updated.manual());
		assertEquals(List.of(new TaskSplitInterval(40L, 50L)), updated.imported());
		assertEquals(10L, current.totalLength() - updated.totalLength(), "only the leveling gap is removed");
	}

	@Test
	void removingOverlappingLevelingKeepsTheManualAndImportedPortions() {
		TaskSplitInterval manual = new TaskSplitInterval(0L, 10L);
		TaskSplitInterval leveling = new TaskSplitInterval(5L, 25L);
		TaskSplitInterval imported = new TaskSplitInterval(20L, 30L);
		TaskSplitIntervalSet current = TaskSplitIntervalSet.of(List.of(manual), List.of(leveling), List.of(imported));

		TaskSplitIntervalSet updated = current.withoutLevelingGenerated();

		assertEquals(List.of(new TaskSplitInterval(0L, 30L)), current.intervals(), "leveling bridges the two gaps");
		assertEquals(List.of(manual, imported), updated.intervals(), "remove only coverage unique to leveling");
		assertEquals(20L, updated.totalLength());
		assertEquals(List.of(manual), updated.manual());
		assertEquals(List.of(imported), updated.imported());
		assertEquals(List.of(), updated.levelingGenerated());
		assertEquals(List.of(leveling), current.levelingGenerated(), "the original snapshot must be unchanged");
	}

	@Test
	void removingLevelingCoverageWithoutLevelingGapsReturnsTheSameSet() {
		TaskSplitIntervalSet current = TaskSplitIntervalSet.of(List.of(new TaskSplitInterval(0L, 10L)), List.of());

		assertSame(current, current.withoutLevelingGenerated());
	}

	@Test
	void importedGapsReplaceTheImportedProvenanceAndRecomputeCoverage() {
		TaskSplitIntervalSet current = TaskSplitIntervalSet.of(
			List.of(new TaskSplitInterval(0L, 10L)), List.of(), List.of(new TaskSplitInterval(40L, 50L)));

		TaskSplitIntervalSet updated = current.withImported(List.of(new TaskSplitInterval(10L, 25L)));

		assertEquals(List.of(new TaskSplitInterval(10L, 25L)), updated.imported());
		assertEquals(List.of(new TaskSplitInterval(0L, 25L)), updated.intervals());
		assertEquals(25L, updated.totalLength());
		assertEquals(List.of(new TaskSplitInterval(40L, 50L)), current.imported());
	}

	@Test
	void emptySetHasNoCoverageAndRejectsNothing() {
		assertSame(TaskSplitIntervalSet.EMPTY, TaskSplitIntervalSet.of(List.of(), List.of(), List.of()));
		assertEquals(List.of(), TaskSplitIntervalSet.EMPTY.intervals());
		assertEquals(0L, TaskSplitIntervalSet.EMPTY.totalLength());
		assertFalse(TaskSplitIntervalSet.EMPTY.covers(new TaskSplitInterval(0L, 1L), false));
	}
}
