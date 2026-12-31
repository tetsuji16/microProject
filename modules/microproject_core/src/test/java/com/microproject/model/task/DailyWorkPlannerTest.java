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

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.microproject.model.task.DailyWorkPlanner.Candidate;
import static com.microproject.model.task.DailyWorkPlanner.State.*;
import static org.junit.jupiter.api.Assertions.*;

class DailyWorkPlannerTest {
	private final LocalDate day = LocalDate.of(2026, 12, 31);
	private final Candidate active = new Candidate("A", "me", ACTIVE, null, null, 0);
	private final Candidate urgent = new Candidate("B", "me", READY, day, null, 120);

	@Test
	void ordersByBufferThenDeadlineThenId() {
		var c = new Candidate("C", "me", READY, null, day, 50);
		var d = new Candidate("D", "me", READY, day, day, 50);
		var e = new Candidate("E", "me", READY, day, day.minusDays(1), 50);
		var tasks = List.of(d, c, active, e, urgent, urgent);
		var queue = DailyWorkPlanner.plan(tasks, "me", day, 5);
		assertEquals(List.of(active), queue.active());
		assertEquals(List.of(urgent, e, c, d), queue.suggested());
		assertEquals(List.of(urgent), DailyWorkPlanner.plan(tasks, "me", day, 2).suggested());
	}

	@Test
	void overLimitPreservesActiveWork() {
		var tasks = List.of(active, urgent);
		var queue = DailyWorkPlanner.plan(tasks, "me", day, 0);
		assertEquals(List.of(active), queue.active());
		assertTrue(queue.suggested().isEmpty());
		assertThrows(IllegalArgumentException.class, () -> DailyWorkPlanner.plan(tasks, "me", day, -1));
	}

	@Test
	void excludesIneligibleWorkAcrossYearBoundary() {
		var tomorrow = new Candidate("T", "me", READY, day.plusDays(1), day, 99);
		var tasks = List.of(tomorrow, new Candidate("X", "other", ACTIVE, day, day, 100),
				new Candidate("Y", "me", BLOCKED, day, day, 100),
				new Candidate("Z", "me", DONE, day, day, 100),
				new Candidate("S", "me", SUMMARY, day, day, 100),
				new Candidate("U", "me", READY, null, null, 100));
		var queue = DailyWorkPlanner.plan(tasks, "me", day, 5);
		assertTrue(queue.active().isEmpty());
		assertTrue(queue.suggested().isEmpty());
		assertEquals(List.of(tomorrow), DailyWorkPlanner.plan(tasks, "me", day.plusDays(1), 5).suggested());
	}

	@Test
	void conflictingSnapshotsOfOneTaskCannotConsumeTwoSlots() {
		var changed = new Candidate("A", "me", READY, day, day, 99);
		assertThrows(IllegalArgumentException.class,
			() -> DailyWorkPlanner.plan(List.of(active, changed), "me", day, 2));
		var other = new Candidate("A", "other", READY, day, day, 99);
		assertEquals(List.of(active), DailyWorkPlanner.plan(List.of(active, other), "me", day, 2).active());
	}
}
