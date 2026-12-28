/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.assignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.model.assignment.contour.FillerContourBucket;
import com.microproject.model.assignment.contour.PersonalContourBucket;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.task.TaskSplitInterval;

/**
 * The single conversion between a position in the work profile of an assignment and the working time from
 * its start to a date (#3366). The gaps of a split are held by the task, and a profile normally does not
 * contain them: work at a position happens after every gap before it. A profile that already leaves a gap
 * empty contains it, and it is not counted again.
 */
public final class SplitPositions {
	/** No gaps: a position is its own offset. */
	static final SplitPositions NONE = new SplitPositions(List.of());

	/** Working time that is missing from the profile before the given position. */
	private record Gap(long position, long length) {
	}

	private final List<Gap> gaps;

	private SplitPositions(List<Gap> gaps) {
		this.gaps = gaps;
	}

	/** Working time with work of the profile between two positions. */
	interface Profile {
		long timeWithWork(long from, long to);
	}

	static SplitPositions of(WorkCalendar calendar, long taskStart, long assignmentStart,
			List<TaskSplitInterval> intervals, long profileDuration, Profile profile) {
		if (intervals.isEmpty() || taskStart == 0L || assignmentStart == 0L) return NONE;
		List<Gap> result = new ArrayList<>(intervals.size());
		long missing = 0L;
		for (TaskSplitInterval interval : intervals) {
			long gapStart = taskStart + interval.startOffset();
			long length = calendar.compare(taskStart + interval.endOffset(), gapStart, false);
			long from = calendar.compare(gapStart, assignmentStart, false) - missing;
			long to = from + length;
			from = Math.max(0L, from);
			// A gap before the assignment starts, or after its last work, moves nothing.
			if (to <= from || from >= profileDuration) continue;
			long covered = Math.min(to, profileDuration);
			long contained = covered - from - profile.timeWithWork(from, covered);
			long lost = to - from - contained;
			if (lost <= 0L) continue;
			result.add(new Gap(from, lost));
			missing += lost;
		}
		return result.isEmpty() ? NONE : new SplitPositions(result);
	}

	boolean isEmpty() {
		return gaps.isEmpty();
	}

	/** Working time of all gaps that the profile does not contain. */
	public long total() {
		long total = 0L;
		for (Gap gap : gaps) total += gap.length();
		return total;
	}

	/**
	 * Working time from the assignment start to a profile position. A position at the start of a gap is the
	 * end of the work before the gap, or the start of the work after it.
	 */
	long offsetOf(long position, boolean endOfWork) {
		long offset = position;
		for (Gap gap : gaps)
			if (gap.position() < position || !endOfWork && gap.position() == position) offset += gap.length();
		return offset;
	}

	/** The profile position of a working-time offset. Every offset inside a gap has the position of the gap. */
	long positionOf(long offset) {
		long removed = 0L;
		for (Gap gap : gaps) {
			long start = gap.position() + removed;
			if (offset <= start) break;
			removed += Math.min(gap.length(), offset - start);
		}
		return offset - removed;
	}

	/**
	 * The profile with the missing gaps inserted as periods without work. The pieces of an interrupted bucket
	 * are recorded with it, for amounts that belong to the bucket and not to its time.
	 */
	AbstractContourBucket[] insert(AbstractContourBucket[] buckets, long profileDuration, double units,
			Map<AbstractContourBucket, AbstractContourBucket> sources) {
		if (gaps.isEmpty()) return buckets;
		List<AbstractContourBucket> result = new ArrayList<>(buckets.length + 2 * gaps.size());
		int next = 0;
		long position = 0L;
		for (AbstractContourBucket bucket : buckets) {
			long end = position + bucket.getBucketDuration(profileDuration);
			long from = position;
			while (next < gaps.size() && gaps.get(next).position() < end) {
				long at = Math.max(from, gaps.get(next).position());
				if (at > from)
					result.add(piece(bucket, at - from, units, sources));
				result.add(FillerContourBucket.getInstance(gaps.get(next++).length()));
				from = at;
			}
			if (from == position) result.add(bucket);
			else if (end > from)
				result.add(piece(bucket, end - from, units, sources));
			position = end;
		}
		return result.toArray(AbstractContourBucket[]::new);
	}

	private static AbstractContourBucket piece(AbstractContourBucket bucket, long duration, double units,
			Map<AbstractContourBucket, AbstractContourBucket> sources) {
		AbstractContourBucket piece = PersonalContourBucket.getInstance(duration, bucket.getEffectiveUnits(units));
		sources.put(piece, bucket);
		return piece;
	}
}
