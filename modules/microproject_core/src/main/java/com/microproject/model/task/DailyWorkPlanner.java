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
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

/** A read-only daily queue for one assignee. Resolve calendars and dependency
 * types in the scheduler before constructing candidates. IDs include project scope.
 */
public final class DailyWorkPlanner {
	private DailyWorkPlanner() {}

	public enum State { READY, BLOCKED, ACTIVE, DONE, SUMMARY }

	/** A null date is unconstrained. Buffer consumption may exceed 100 percent. */
	public record Candidate(String id, String assignee, State state, LocalDate start,
			LocalDate due, double bufferPercent) {
		public Candidate {
			Objects.requireNonNull(id);
			Objects.requireNonNull(assignee);
			Objects.requireNonNull(state);
			if (!Double.isFinite(bufferPercent)) {
				throw new IllegalArgumentException("Invalid buffer consumption");
			}
		}
	}

	private static final Comparator<Candidate> PRIORITY =
			Comparator.comparingDouble(Candidate::bufferPercent).reversed()
					.thenComparing(Candidate::due, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(Candidate::id);

	/** The order of the queues: most buffer consumed first, then the earliest due date. */
	public static List<Candidate> byPriority(Collection<Candidate> tasks) {
		return tasks.stream().sorted(PRIORITY).toList();
	}

	public record Queue(List<Candidate> active, List<Candidate> suggested) {
		public Queue {
			active = List.copyOf(active);
			suggested = List.copyOf(suggested);
		}
	}

	/** Future starts remain ineligible even if their deadline is already past.
	 * Include unscheduled work only when due today or overdue. */
	public static Queue plan(Collection<Candidate> tasks, String assignee, LocalDate today, int limit) {
		Objects.requireNonNull(today);
		Objects.requireNonNull(assignee);
		if (limit < 0) {
			throw new IllegalArgumentException("Negative WIP limit");
		}
		var byId = new HashMap<String, Candidate>();
		for (Candidate task : tasks) {
			if (!task.assignee().equals(assignee)) continue;
			var previous = byId.putIfAbsent(task.id(), task);
			if (previous != null && !previous.equals(task))
				throw new IllegalArgumentException("Conflicting snapshots for the same task");
		}
		var owned = byId.values();
		var active = owned.stream().filter(t -> t.state() == State.ACTIVE).sorted(PRIORITY).toList();
		var suggested = owned.stream()
				.filter(t -> t.state() == State.READY)
				.filter(t -> t.start() != null ? !t.start().isAfter(today)
						: t.due() != null && !t.due().isAfter(today))
				.sorted(PRIORITY)
				.limit(Math.max(0, limit - active.size()))
				.toList();
		return new Queue(active, suggested);
	}
}
