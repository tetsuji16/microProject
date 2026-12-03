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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Immutable split provenance of one task: the intervals the user created, the intervals resource
 * leveling generated, and the gaps imported from an external file. The effective (merged) coverage
 * is derived here, so the task aggregate only stores the three lists and applies the resulting
 * finish/event side effects.
 */
public final class TaskSplitIntervalSet {
	private static final Comparator<TaskSplitInterval> BY_START =
		Comparator.comparingLong(TaskSplitInterval::startOffset);

	public static final TaskSplitIntervalSet EMPTY =
		new TaskSplitIntervalSet(List.of(), List.of(), List.of());

	private final List<TaskSplitInterval> manual;
	private final List<TaskSplitInterval> levelingGenerated;
	private final List<TaskSplitInterval> imported;
	private final List<TaskSplitInterval> intervals;
	private final long totalLength;

	private TaskSplitIntervalSet(List<TaskSplitInterval> manual, List<TaskSplitInterval> levelingGenerated,
			List<TaskSplitInterval> imported) {
		this.manual = sorted(manual);
		this.levelingGenerated = sorted(levelingGenerated);
		this.imported = sorted(imported);
		this.intervals = union(this.manual, this.levelingGenerated, this.imported);
		this.totalLength = totalLength(this.intervals);
	}

	public static TaskSplitIntervalSet of(List<TaskSplitInterval> manual,
			List<TaskSplitInterval> levelingGenerated) {
		return of(manual, levelingGenerated, List.of());
	}

	public static TaskSplitIntervalSet of(List<TaskSplitInterval> manual,
			List<TaskSplitInterval> levelingGenerated, List<TaskSplitInterval> imported) {
		if (manual.isEmpty() && levelingGenerated.isEmpty() && imported.isEmpty()) return EMPTY;
		return new TaskSplitIntervalSet(manual, levelingGenerated, imported);
	}

	public List<TaskSplitInterval> manual() {
		return manual;
	}

	public List<TaskSplitInterval> levelingGenerated() {
		return levelingGenerated;
	}

	public List<TaskSplitInterval> imported() {
		return imported;
	}

	/** Merged coverage of every provenance list, ordered by start offset. */
	public List<TaskSplitInterval> intervals() {
		return intervals;
	}

	public long totalLength() {
		return totalLength;
	}

	/**
	 * Whether an interval of the same provenance already covers the candidate. A gap that only
	 * partially overlaps an existing one is not covered, so it is still added and merged.
	 */
	public boolean covers(TaskSplitInterval candidate, boolean levelingGenerated) {
		for (TaskSplitInterval existing : levelingGenerated ? this.levelingGenerated : manual)
			if (existing.startOffset() <= candidate.startOffset() && existing.endOffset() >= candidate.endOffset())
				return true;
		return false;
	}

	/** Adds the interval to its provenance list and recomputes the merged coverage. */
	public TaskSplitIntervalSet withInterval(TaskSplitInterval added, boolean levelingGenerated) {
		List<TaskSplitInterval> nextManual = levelingGenerated ? manual : append(manual, added);
		List<TaskSplitInterval> nextLeveling =
			levelingGenerated ? append(this.levelingGenerated, added) : this.levelingGenerated;
		return new TaskSplitIntervalSet(nextManual, nextLeveling, imported);
	}

	/** Removes only leveling-generated coverage; user and imported gaps are preserved. */
	public TaskSplitIntervalSet withoutLevelingGenerated() {
		if (levelingGenerated.isEmpty()) return this;
		return new TaskSplitIntervalSet(manual, List.of(), imported);
	}

	public TaskSplitIntervalSet withImported(List<TaskSplitInterval> imported) {
		return new TaskSplitIntervalSet(manual, levelingGenerated, imported);
	}

	private static List<TaskSplitInterval> append(List<TaskSplitInterval> intervals, TaskSplitInterval added) {
		ArrayList<TaskSplitInterval> result = new ArrayList<>(intervals.size() + 1);
		result.addAll(intervals);
		result.add(added);
		return result;
	}

	private static List<TaskSplitInterval> sorted(List<TaskSplitInterval> intervals) {
		if (intervals.isEmpty()) return List.of();
		ArrayList<TaskSplitInterval> result = new ArrayList<>(intervals);
		result.sort(BY_START);
		return List.copyOf(result);
	}

	private static List<TaskSplitInterval> union(List<TaskSplitInterval> first, List<TaskSplitInterval> second,
			List<TaskSplitInterval> third) {
		ArrayList<TaskSplitInterval> sorted = new ArrayList<>(first.size() + second.size() + third.size());
		sorted.addAll(first);
		sorted.addAll(second);
		sorted.addAll(third);
		sorted.sort(BY_START);
		ArrayList<TaskSplitInterval> merged = new ArrayList<>(sorted.size());
		for (TaskSplitInterval interval : sorted) {
			if (merged.isEmpty() || merged.getLast().endOffset() < interval.startOffset()) {
				merged.add(interval);
			} else {
				TaskSplitInterval last = merged.removeLast();
				merged.add(new TaskSplitInterval(last.startOffset(), Math.max(last.endOffset(), interval.endOffset())));
			}
		}
		return List.copyOf(merged);
	}

	private static long totalLength(List<TaskSplitInterval> intervals) {
		long total = 0L;
		for (TaskSplitInterval interval : intervals)
			total = Math.addExact(total, interval.endOffset() - interval.startOffset());
		return total;
	}
}
