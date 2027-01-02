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
package com.microproject.model.calendar;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import org.apache.commons.lang3.time.DateUtils;

import com.microproject.datatype.Duration;
import com.microproject.schedule.criticalpath.CriticalPath;
import com.microproject.util.ErrorLogger;
import com.microproject.util.DateTime;

/**
 * This class holds specific calendar informatin either for a base calendar or a concrete one, as well as date math functions
 */
public class CalendarDefinition implements WorkCalendar, Cloneable {
	static final long serialVersionUID = 73883742020831L;
	private static final Logger logger = Logger.getLogger(CalendarDefinition.class.getName());
	TreeSet<WorkDay> dayExceptions = null;
	WorkDay[] exceptions = null;
	private List<WorkWeekPeriod> workWeekPeriods;
	private List<RecurringCalendarException> recurringExceptions;
	WorkWeek week = new WorkWeek();
	protected long id=-1L;
	private String name = "CalendarDefinition";

	// Cache for add() results during scheduling passes. Cleared after each pass.
	ConcurrentHashMap<AddCacheKey, Long> addCache = new ConcurrentHashMap<>(256);
	private transient volatile long addCacheGeneration;

	/**
	 *
	 */
	public CalendarDefinition() {
		super();
		dayExceptions = new TreeSet<>();
	}

	public CalendarDefinition(CalendarDefinition base, CalendarDefinition differences) {
		if (base == null) {
			week = new WorkWeek();
		} else {
			week = base.week.clone(); // copy the week days
			for (WorkWeekPeriod period : base.getWorkWeekPeriods())
				addOrReplaceWorkWeekPeriod(period);
			for (RecurringCalendarException exception : base.getRecurringExceptions())
				addOrReplaceRecurringException(exception);
		}
		week.addDaysFrom(differences.week); // Now replace any special weekdays
		for (WorkWeekPeriod difference : differences.getWorkWeekPeriods()) addOrReplaceWorkWeekPeriod(difference);
		for (RecurringCalendarException exception : differences.getRecurringExceptions())
			addOrReplaceRecurringException(exception);

		dayExceptions = new TreeSet<>();
		// Only authored exception days participate in inheritance. A synthetic
		// endpoint must not conceal an inherited exception with the same date.
		for (WorkDay difference : differences.dayExceptions)
			if (!isSentinel(difference)) dayExceptions.add(difference);
		if (base != null)
			for (WorkDay inherited : base.dayExceptions)
				if (!isSentinel(inherited)) dayExceptions.add(inherited);
		addSentinelsAndMakeArray();

		if (!testValid())
			logger.warning("calendar is invalid " + this.getName());
	}

	public boolean testValid() {
		if (week == null)
			return false;
		for (int i = 0; i < 7; i++)
			if (week.getWeekDay(i) == null)
				return false;
		return true;

	}
	void addSentinelsAndMakeArray() {
		// Endpoint markers are derived iteration data, never authoritative dates.
		exceptions = buildExceptionArray();
	}

	private WorkDay[] buildExceptionArray() {
		TreeSet<WorkDay> allExceptions = new TreeSet<>();
		if (recurringExceptions != null)
			for (RecurringCalendarException recurring : recurringExceptions)
				for (WorkDay occurrence : recurring.getOccurrences()) allExceptions.add(occurrence);
		// An explicitly dated exception overrides a recurring exception on the same day.
		for (WorkDay exception : dayExceptions) {
			if (isSentinel(exception)) continue;
			allExceptions.remove(exception);
			allExceptions.add(exception);
		}
		// Preserve the historical derived endpoint entries when unoccupied.
		// Explicit or recurring real days have precedence at equal dates.
		allExceptions.add(WorkDay.MINIMUM);
		allExceptions.add(WorkDay.MAXIMUM);
		return allExceptions.toArray(WorkDay[]::new);

	}

	/**
	 * Total working time of the week, treating null weekdays as the default
	 * working day (matching the {@link CalendarIterator} behavior). Used when
	 * {@link WorkWeek#getDuration()} is zero so that an uninitialized week is
	 * not mistaken for a calendar without working time (issue #175).
	 */
	private long effectiveWeekDuration() {
		long total = 0;
		for (int i = 0; i < WorkWeek.DAYS_IN_WEEK; i++) {
			WorkDay day = week.getWeekDay(i);
			total += (day == null ? WorkDay.getDefaultWorkDay() : day).getDuration();
		}
		return total;
	}

	/**
	 * Whether the week contributes no working time at all (after resolving null
	 * weekdays to the default working day). Such a week is invalid - the
	 * codebase rejects zero-working-time weeks elsewhere (intersectWith throws
	 * InvalidCalendarIntersectionException) - so scheduling against it falls
	 * back to elapsed-time arithmetic in calculateAddition() (issue #175).
	 * Exception days are deliberately not consulted: they cannot rescue a
	 * degenerate week when the schedule direction never reaches them, which
	 * would let the per-day fine-tuning walk in addScheduledTime loop forever.
	 */
	private boolean hasNoWorkingTime() {
		if (week.getDuration() > 0) {
			return false;
		}
		return effectiveWeekDuration() <= 0;
	}
	public WorkDay[] getExceptions() {
		return exceptions;
	}

	/** Marker identity, not the date itself: a user exception can begin at the epoch. */
	private static boolean isSentinel(WorkDay day) {
		return day == WorkDay.MINIMUM || day == WorkDay.MAXIMUM;
	}

	WorkDay[] getLocalExceptionDays() {
		return dayExceptions.stream()
			.filter(day -> !isSentinel(day))
			.map(WorkDay::clone)
			.toArray(WorkDay[]::new);
	}

	/** Returns a defensive copy of the explicit exception days in this definition. */
	public WorkDay[] getExceptionDays() {
		return getLocalExceptionDays();
	}

	/** Canonicalize empty lists written by transitional builds and legacy fixtures. */
	private void readObject(ObjectInputStream input) throws IOException, ClassNotFoundException {
		input.defaultReadObject();
		if (workWeekPeriods != null && workWeekPeriods.isEmpty()) workWeekPeriods = null;
		// Derived endpoint identity does not survive ordinary Java deserialization.
		// Rebuild from the authoritative dated exceptions, not serialized markers.
		// A legacy dated exception at zero is ambiguous: do not delete it.
		if (exceptions != null) exceptions = buildExceptionArray();
	}

	public List<WorkWeekPeriod> getWorkWeekPeriods() {
		return workWeekPeriods == null ? Collections.emptyList() : Collections.unmodifiableList(workWeekPeriods);
	}

	public List<RecurringCalendarException> getRecurringExceptions() {
		return recurringExceptions == null ? Collections.emptyList() : Collections.unmodifiableList(recurringExceptions);
	}

	void addOrReplaceRecurringException(RecurringCalendarException exception) {
		if (recurringExceptions == null) recurringExceptions = new ArrayList<>();
		WorkDay template = exception.getTemplate();
		recurringExceptions.removeIf(existing -> existing.getTemplate().getStart() == template.getStart()
			&& java.util.Objects.equals(existing.getTemplate().getDescription(), template.getDescription()));
		recurringExceptions.add(exception.clone());
	}

	void removeRecurringException(RecurringCalendarException exception) {
		if (recurringExceptions == null) return;
		WorkDay template = exception.getTemplate();
		recurringExceptions.removeIf(existing -> existing.getTemplate().getStart() == template.getStart()
			&& java.util.Objects.equals(existing.getTemplate().getDescription(), template.getDescription()));
		exceptions = buildExceptionArray();
	}

	void addOrReplaceWorkWeekPeriod(WorkWeekPeriod period) {
		if (workWeekPeriods == null) workWeekPeriods = new ArrayList<>();
		workWeekPeriods.removeIf(existing -> existing.hasSameRange(period));
		workWeekPeriods.add(period.clone());
	}

	void removeWorkWeekPeriod(WorkWeekPeriod period) {
		if (workWeekPeriods != null)
			workWeekPeriods.removeIf(existing -> existing.hasSameRange(period));
	}

	public WorkDay getWeekDay(int d) {
		return week.getWeekDay(d);
	}
	void addOrReplaceException(WorkDay exceptionDay) {
		dayExceptions.remove(exceptionDay); // remove any existing
		dayExceptions.add(exceptionDay);
		exceptions = buildExceptionArray();
	}


	@Override
	public CalendarDefinition clone() throws CloneNotSupportedException {
		CalendarDefinition newOne = (CalendarDefinition) super.clone();
		newOne.week = week.clone();
		newOne.dayExceptions = new TreeSet<>();

		for (WorkDay dayException : dayExceptions)
			if (!isSentinel(dayException)) newOne.dayExceptions.add(dayException.clone());
		newOne.workWeekPeriods = null;
		if (workWeekPeriods != null) {
			newOne.workWeekPeriods = new ArrayList<>(workWeekPeriods.size());
			for (WorkWeekPeriod period : workWeekPeriods) newOne.workWeekPeriods.add(period.clone());
		}
		newOne.recurringExceptions = null;
		if (recurringExceptions != null) {
			newOne.recurringExceptions = new ArrayList<>(recurringExceptions.size());
			for (RecurringCalendarException exception : recurringExceptions)
				newOne.recurringExceptions.add(exception.clone());
		}
		newOne.exceptions = newOne.buildExceptionArray();
		return newOne;
	}


	/**
	 * This method adjusts the given time to a working time in the calendar.
	 * The algorithm just subtracts a tick and adds it back for sooner or vice versa for later
	 * @param date
	 * @param useSooner
	 * @return
	 */
	public long adjustInsideCalendar(long date, boolean useSooner) {
		long result;
		if (date < 0) {
			date = -date;
			useSooner = !useSooner;
		}
		if (useSooner) {
			long backOne = add(date,-MILLIS_IN_MINUTE,useSooner);
			result =add(backOne,MILLIS_IN_MINUTE,useSooner);
		} else {
			long aheadOne = add(date,MILLIS_IN_MINUTE,useSooner);
			result =add(aheadOne,-MILLIS_IN_MINUTE,useSooner);
		}
		return result;
	}



/**
	 * Cache key for add() results. Uses three primitive fields for minimal overhead.
	 */
	private record AddCacheKey(long date, long duration, boolean useSooner) {}

	/**
	 * Clear the add() result cache. Called after each scheduling pass to prevent stale results.
	 */
	public synchronized void clearAddCache() {
		addCacheGeneration++;
		addCache.clear();
	}

	private static final ThreadLocal<AddCacheScope> currentAddCacheScope = new ThreadLocal<>();

	/** A scheduling operation's cache ownership boundary, isolated to its thread. */
	public static final class AddCacheScope implements AutoCloseable {
		private final AddCacheScope parent;
		private final IdentityHashMap<CalendarDefinition, ScopedAddCache> caches =
				new IdentityHashMap<>();
		private boolean closed;

		private AddCacheScope(AddCacheScope parent) {
			this.parent = parent;
		}

		@Override
		public void close() {
			if (closed)
				return;
			if (currentAddCacheScope.get() != this)
				throw new IllegalStateException("Calendar add-cache scopes must close in LIFO order");
			caches.clear();
			currentAddCacheScope.set(parent);
			if (parent == null)
				currentAddCacheScope.remove();
			closed = true;
		}

		private long add(CalendarDefinition calendar, AddCacheKey key) {
			while (true) {
				long generation = calendar.addCacheGeneration;
				ScopedAddCache cache = caches.get(calendar);
				if (cache == null || cache.generation != generation) {
					cache = new ScopedAddCache(generation);
					caches.put(calendar, cache);
				}
				Long cached = cache.values.get(key);
				if (cached != null) {
					if (generation == calendar.addCacheGeneration)
						return cached.longValue();
					continue;
				}
				long result = calendar.calculateAddition(key.date(), key.duration(), key.useSooner());
				if (generation != calendar.addCacheGeneration)
					continue;
				cache.values.put(key, result);
				return result;
			}
		}

		int cachedCalendarCount() {
			return caches.size();
		}

		int cachedResultCount(CalendarDefinition calendar) {
			ScopedAddCache cache = caches.get(calendar);
			return cache == null ? 0 : cache.values.size();
		}
	}

	private static final class ScopedAddCache {
		private final long generation;
		private final ConcurrentHashMap<AddCacheKey, Long> values = new ConcurrentHashMap<>(256);

		private ScopedAddCache(long generation) {
			this.generation = generation;
		}
	}

	/** Begins a scheduling-scoped cache that is cleared on close. */
	public static AddCacheScope beginAddCacheScope() {
		AddCacheScope scope = new AddCacheScope(currentAddCacheScope.get());
		currentAddCacheScope.set(scope);
		return scope;
	}

	/**
	 * Add a duration to a date, following the calendar.  The duration is in milliseconds.  The date can be positive or negative.
	 * The time required by the algorithm is determined by the number of exceptions encountered and not the duration itself.
	 * To handle reverse scheduling, the date can be negative.  In this case, the date is converted to a positive value, but the duration
	 * is negated.
	 */
	public long add(long date, long duration, boolean useSooner) {
		if (date == 0) // don't bother treating null dates since they will never be valid for calculations
			return 0;
		AddCacheKey key = new AddCacheKey(date, duration, useSooner);
		AddCacheScope scope = currentAddCacheScope.get();
		if (scope != null)
			return scope.add(this, key);
		while (true) {
			long generation = addCacheGeneration;
			Long cached = addCache.get(key);
			if (cached != null) {
				if (generation == addCacheGeneration)
					return cached.longValue();
				continue;
			}
			long result = calculateAddition(date, duration, useSooner);
			if (generation != addCacheGeneration)
				continue;
			addCache.put(key, result);
			return result;
		}
	}

	private long calculateAddition(long date, long duration, boolean useSooner) {
		boolean negative = date < 0;
		boolean forward = true;
		boolean elapsed = Duration.isElapsed(duration);
		duration = Duration.millis(duration);
		if (negative) {
			date = -date;
			duration = -duration;
			useSooner = !useSooner;
			if (duration == 0) {
				forward = false;
			}
		}
		long result;
		if (elapsed) {
			result = addElapsedTime(date, duration);
		} else if (hasNoWorkingTime()) {
			// Issue #175: the calendar has no working time at all. Schedule as
			// elapsed time - the same date + duration arithmetic addElapsedTime
			// performs, without the adjustInsideCalendar normalization which
			// would recurse into add(). This keeps degenerate calendars from
			// dividing by a zero week duration or walking non-working days
			// forever, and is sign-consistent with the elapsed path.
			result = date + duration;
		} else {
			result = addScheduledTime(date, duration, useSooner, forward);
		}
		return negative ? -result : result;
	}

	private long addElapsedTime(long date, long duration) {
		// Elapsed durations advance the wall clock exactly. Work-time normalization
		// belongs to the task start/finish calculation that consumes this date.
		return date + duration;
	}

	private long addScheduledTime(long date, long duration, boolean useSooner, boolean forward) {
		if (duration < 0) {
			forward = false;
			duration = -duration;
		}
		CalendarIterator iterator = CalendarIteratorFactory.getInstance();
		if (iterator == null) {
			return date;
		}
		try {
			return addScheduledTime(date, duration, useSooner, forward, iterator);
		} finally {
			CalendarIteratorFactory.recycle(iterator);
		}
	}

	private long addScheduledTime(long date, long duration, boolean useSooner, boolean forward, CalendarIterator iterator) {
		boolean addsNothing = duration == 0;
		long currentDay = iterator.dayOf(date);
		iterator.initialize(this, forward, currentDay);
		WorkingHours current = iterator.getNext(currentDay);
		duration -= current.calcWorkTime(iterator.timeOf(date), forward);

		/*
		 * First, do a rough tuning to get within a week of destination day.
		 * This part of the algorithm sees how many weeks there are in the duration,
		 * subtracts the normal working time for each week, and then adjusts for exceptions.
		 */
		int weekTries = 0;
		long weekDuration = week.getDuration();
		if (weekDuration <= 0) {
			// Uninitialized or degenerate week: resolve null weekdays as default
			// working days so the weekly tuning below divides by the effective
			// duration instead of the cached zero (issue #175). Calendars with no
			// working time at all were already routed to elapsed-time arithmetic
			// in calculateAddition().
			weekDuration = effectiveWeekDuration();
		}
		// Week skipping only adjusts for exception start dates. A ranged
		// exception changes each covered day, so walk those dates explicitly.
		if (hasMultiDayException())
			weekDuration = 0;
		long numWeeks;
		while (weekDuration > 0 && (numWeeks = (duration / weekDuration)) != 0) {
			if (weekTries++ == 4) {
				break;
			}
			currentDay = iterator.nextDay(currentDay);
			currentDay = iterator.moveNumberOfDays((int) (WorkWeek.DAYS_IN_WEEK * (forward ? numWeeks : -numWeeks)), currentDay);
			duration -= (numWeeks * weekDuration);
			duration -= iterator.exceptionDurationDifference(currentDay);

			// Turn back when the weeks went too far. When they fit exactly, turn back only to find
			// the end of the last working time; the next working time still lies ahead (#3148).
			if (duration < 0 || (duration == 0 && forward == useSooner)) {
				iterator.reverseDirection();
				duration = -duration;
				forward = !forward;
			} else {
				currentDay = iterator.prevDay(currentDay);
			}
		}

		/*
		 * Fine tuning: walk the remaining days one by one.
		 * This is guaranteed to go through at most six days.
		 */
		while (duration >= 0) {
			if (duration == 0 && (forward == useSooner)) {
				break;
			}
			currentDay = iterator.nextDay(currentDay);
			current = iterator.getNext(currentDay);
			duration -= current.getDuration();
		}

		long time = -1;
		while (true) {
			// Forward, -duration is the work left in the day; backward, the work done in it.
			long work = forward ? current.getDuration() + duration : -duration;
			boolean sooner = useSooner;
			// Adding nothing must not move back over a break, or a milestone would finish
			// before it starts. It stays at the end of a range only if it was not past it.
			if (addsNothing)
				sooner = !forward || useSooner && date <= currentDay + current.calcTimeAtWork(work, true);
			time = current.calcTimeAtWork(work, sooner);
			if (time != -1) {
				break;
			}
			// Adding nothing to a day off moves to the nearest edge of a working day and not across its work (#4270).
			currentDay = iterator.nextDay(currentDay);
			current = iterator.getNext(currentDay);
			duration -= current.getDuration();
		}
		return currentDay + time;
	}


	/**
	 * Get difference of two dates: laterDate - earlierDate according to calendar
	 */
	public long compare(long laterDate, long earlierDate, boolean elapsed) {
		boolean negative = laterDate < 0;
		if (negative) {
			laterDate = -laterDate;
			earlierDate = -earlierDate;
		}

		if (elapsed) { // if the desired duration is elapsed time, then just to a simple subtraction
			return laterDate - earlierDate;
		}

		long result = compareScheduledTime(laterDate, earlierDate);
		return negative ? -result : result;
	}

	private long compareScheduledTime(long laterDate, long earlierDate) {
		long swap = 0;
		if (laterDate < earlierDate) {
			swap = earlierDate;
			earlierDate = laterDate;
			laterDate = swap;
		}
		if (earlierDate == 0) {
			return laterDate;
		}

		CalendarIterator iterator = CalendarIteratorFactory.getInstance();
		if (iterator == null) {
			return laterDate - earlierDate;
		}
		try {
			return compareScheduledTime(laterDate, earlierDate, iterator, swap);
		} finally {
			CalendarIteratorFactory.recycle(iterator);
		}
	}

	private long compareScheduledTime(long laterDate, long earlierDate, CalendarIterator iterator, long swap) {
		long earlierDay = iterator.dayOf(earlierDate);
		long laterDay = iterator.dayOf(laterDate);
		iterator.initialize(this, true, earlierDay);
		WorkingHours current = iterator.getNext(earlierDay);
		long duration = current.calcWorkTimeAfter(iterator.timeOf(earlierDate));
		long currentDay = iterator.nextDay(earlierDay);

		long numWeeks = hasMultiDayException() ? 0
			: (iterator.dayOf(laterDate) - currentDay) / WorkWeek.MS_IN_WEEK;
		if (numWeeks != 0) {
			currentDay = iterator.moveNumberOfDays((int) (WorkWeek.DAYS_IN_WEEK * numWeeks), currentDay);
			duration += numWeeks * week.getDuration();
			duration += iterator.exceptionDurationDifference(currentDay);
		}

		for (; currentDay <= laterDay; currentDay = iterator.nextDay(currentDay)) {
			current = iterator.getNext(currentDay);
			duration += current.getDuration();
		}

		duration -= current.calcWorkTimeAfter(iterator.timeOf(laterDate));
		return (swap == 0) ? duration : -duration;
	}


/**
 * Reuses calendar iterators on the thread that computes a schedule.  Each iterator owns
 * a {@link Calendar}, so allocating one per call would cost more than the arithmetic it
 * supports.  Borrow and recycle always happen on the same thread inside one call, so a
 * thread-local stack needs no locking, hands nested borrowers distinct instances, and
 * never makes one thread wait for another.
 */
	static final class CalendarIteratorFactory {
		static final int MAX_IDLE_PER_THREAD = 8;
		private static final ThreadLocal<ArrayDeque<CalendarIterator>> IDLE = ThreadLocal.withInitial(ArrayDeque::new);

		private CalendarIteratorFactory() {
		}

		static CalendarIterator getInstance() {
			CalendarIterator iterator = IDLE.get().pollFirst();
			return iterator != null ? iterator : new CalendarIterator();
		}

		static void recycle(CalendarIterator iterator) {
			if (iterator == null)
				return;
			// Drop references so an idle iterator does not keep a calendar alive.
			iterator.calendar = null;
			iterator.week = null;
			iterator.exceptions = null;
			ArrayDeque<CalendarIterator> idle = IDLE.get();
			if (idle.size() < MAX_IDLE_PER_THREAD)
				idle.addFirst(iterator);
		}

		static int idleCount() {
			return IDLE.get().size();
		}
	}

/**
 * This class is an iterator which is used to return week days or exception days
 *
 */
	static final class CalendarIterator {
		WorkDay[] exceptions;
		WorkWeek week;
		Calendar scratchDate; // will get reused since this class is recycled

		long exceptionDay;
		int i;
		boolean forward;
		boolean rangeExceptions;
		CalendarDefinition calendar;
		int step;


		private CalendarIterator() {
			scratchDate = DateTime.calendarInstance(); // will get reused since this class is recycled
		}
		/**
		 *
		 */
		private void reverseDirection() {
			if (forward) {
				i -=1;
			} else {
				i += 1;
			}
			step = -step;
			forward = !forward;
			seekException();
		}

		public long dayOf(long date) {
			scratchDate.setTimeInMillis(date);
			scratchDate.set(Calendar.HOUR_OF_DAY,0);
			scratchDate.set(Calendar.MINUTE,0);
			scratchDate.set(Calendar.SECOND,0); // Fixed rounding bug as we now go to seconds 8/2/07
			scratchDate.set(Calendar.MILLISECOND,0);
			return scratchDate.getTimeInMillis();
		}

		public long timeOf(long date) {
			return date - dayOf(date);
		}


		private void initialize(CalendarDefinition cal, boolean forward, long day) {
			calendar = cal;
			rangeExceptions = cal.hasMultiDayException();
			exceptions = cal.exceptions;
			week = cal.week;
			this.forward = forward;
			scratchDate.setTimeInMillis(day);
			try {
				DateUtils.truncate(scratchDate,Calendar.DATE);
			} catch (Exception e) {
				ErrorLogger.logOnce("hugedate", "date value is garbage " + scratchDate + "\n" + CriticalPath.getTrace(), e);
			}
			step = (forward) ? 1 : -1;
			i = Arrays.binarySearch(exceptions, scratchDate);
			if (i < 0) {// First day not found
				i = -i-1; // set index for the future
				if (!forward)
					i -= 1;
			}
			seekException();
		}

		public String dump() {
			String result = "CalendarIterator ";
			result += "weekdays\n";
			for (int i = 0; i < 7; i++) {
				result += "day[" + i +"]" + week.getWeekDay(i) +  "\n";
			}
			result += "There are " + exceptions.length + " exceptions\n";
			for (int j = 0; j < exceptions.length; j++) {
				result += "exception" + exceptions[j].toString();
			}
			return result;

		}
		
		private WorkingHours getNext(long day) {
			WorkDay workDay;
			if (rangeExceptions) {
				workDay = calendar.getWorkDay(day);
			} else if (isValidExceptionIndex(i) && day == exceptionDay) {
				workDay = exceptions[i]; // move index, save off new value for exception day
				advanceExceptionIndex();
			} else {
				workDay = week.getWeekDay(dayOfWeek(day));
			}
			
			if (workDay==null)
				workDay=WorkDay.getDefaultWorkDay();
			
			return workDay.getWorkingHours();
		}

		private long exceptionDurationDifference(long endDay) {
			long difference = 0;
			while (shouldTraverseException(endDay)) {
				difference = accumulateExceptionDurationDifference(difference);
				advanceExceptionIndex();
			}
			return difference;

		}

		private boolean shouldTraverseException(long endDay) {
			return isValidExceptionIndex(i) && ((forward && exceptionDay < endDay) || (!forward && exceptionDay > endDay));
		}

		private long accumulateExceptionDurationDifference(long difference) {
			difference -= week.getWeekDay(dayOfWeek(exceptionDay)).getDuration();
			difference += exceptions[i].getDuration();
			return difference;
		}

		private void advanceExceptionIndex() {
			i += step;
			seekException();
		}

		/** The cursor may naturally exhaust either end; reversion can move it back inside. */
		private void seekException() {
			while (isValidExceptionIndex(i) && isSentinel(exceptions[i])) i += step;
			if (isValidExceptionIndex(i)) exceptionDay = exceptions[i].getStart();
		}

		private boolean isValidExceptionIndex(int index) {
			return index >= 0 && index < exceptions.length;
		}

		private int dayOfWeek(long day) {
			scratchDate.setTimeInMillis(day);
			return scratchDate.get(Calendar.DAY_OF_WEEK) -1 ;

		}
		private long moveNumberOfDays(int numberOfDays, long fromDay) {
			scratchDate.setTimeInMillis(fromDay);
			scratchDate.add(Calendar.DATE,numberOfDays);
			return scratchDate.getTimeInMillis();
		}

		private long nextDay(long day) {
			scratchDate.setTimeInMillis(day);
			scratchDate.add(Calendar.DATE,forward ? 1 : -1);
			return scratchDate.getTimeInMillis();
		}
		private long prevDay(long day) {
			scratchDate.setTimeInMillis(day);
			scratchDate.add(Calendar.DATE,forward ? -1 : 1);
			return scratchDate.getTimeInMillis();
		}

	}

	public String getName() {
		return name;
	}

	public String getCategory() {
		return WorkCalendar.CALENDAR_CATEGORY;
	}

	public void setName(String name) {
		if (name == null)
			throw new IllegalArgumentException("Calendar name must not be null");
		this.name = name;
	}

	public CalendarDefinition getConcreteInstance() {
		return this; // doesn't make sense to call this
	}
	public static final int getDayOfWeek(long date) {
		Calendar scratchDate = DateTime.calendarInstance();
		scratchDate.setTimeInMillis(date);
		return scratchDate.get(Calendar.DAY_OF_WEEK) -1 ;
	}


	public final WorkDay getWorkDay(long date) {
		WorkDay dateSpecific = getDateSpecificWorkDay(date);
		return dateSpecific == null ? getWeekDay(date) : dateSpecific;
	}

	/** Returns the effective exception/work-week override, or {@code null} if none applies. */
	final WorkDay getDateSpecificWorkDay(long date) {
		int i = findExceptionIndex(date);
		if (i >= 0) {
			return exceptions[i];
		}
		WorkWeekPeriod period = findWorkWeekPeriod(date);
		if (period != null) {
			WorkDay periodDay = period.workDayForDate(date);
			return periodDay == null ? getWeekDay(date) : periodDay;
		}
		return null;
	}

	private WorkWeekPeriod findWorkWeekPeriod(long date) {
		return selectWorkWeekPeriod(getConcreteInstance().getWorkWeekPeriods(), date);
	}

	/** Among the periods covering a date, the latest start wins; ties go to the later entry. */
	private static WorkWeekPeriod selectWorkWeekPeriod(List<WorkWeekPeriod> periods, long date) {
		WorkWeekPeriod selected = null;
		for (WorkWeekPeriod period : periods) {
			if (period.contains(date) && (selected == null || period.getStart() >= selected.getStart()))
				selected = period;
		}
		return selected;
	}

	private int findExceptionIndex(long date) {
		long day = DateTime.dayFloor(date);
		WorkDay[] concreteExceptions = getConcreteInstance().exceptions;
		int index = Arrays.binarySearch(concreteExceptions, new Date(day));
		if (index >= 0 && !isSentinel(concreteExceptions[index]))
			return index;

		// MSP exceptions can cover date intervals. Find the most recently
		// starting interval that still contains this day, not only an exception
		// whose start exactly equals the requested date.
		for (int candidate = index >= 0 ? index - 1 : -index - 2; candidate >= 0; candidate--) {
			WorkDay exception = concreteExceptions[candidate];
			if (exception.getStart() <= day && exception.getEnd() >= day
					&& !isSentinel(exception))
				return candidate;
		}
		return -1;
	}

	private boolean hasMultiDayException() {
		if (!getConcreteInstance().getWorkWeekPeriods().isEmpty()) return true;
		WorkDay[] concreteExceptions = getConcreteInstance().exceptions;
		for (WorkDay exception : concreteExceptions) {
			if (!isSentinel(exception) && DateTime.dayFloor(exception.getEnd())
					> DateTime.dayFloor(exception.getStart()))
				return true;
		}
		return false;
	}

	private WorkDay getWeekDay(long date) {
		return week.getWeekDay(getDayOfWeek(date));
	}

    public long getId() {
        return id;
    }
    public void setId(long id) {
        this.id = id;
    }
    public long getUniqueId() {
        return id;
    }
    public void setUniqueId(long id) {
        this.id = id;
    }
    transient boolean newId=true;
    public boolean isNew(){
    	return newId;
    }
    public void setNew(boolean newId){
    	this.newId=newId;
    }
	public WorkCalendar getBaseCalendar() {
		return null;
	}

	public boolean dependsOn(WorkCalendar cal) {
		return this == cal;
	}

	public void invalidate() {
		clearAddCache();
	}

	public boolean isInvalid() {
		return !testValid();
	}


	CalendarDefinition intersectWith(CalendarDefinition other) throws InvalidCalendarIntersectionException {
		CalendarDefinition result = new CalendarDefinition();
		result.week = week.intersectWith(other.week);

		WorkDay exceptionDay;
		// merge exceptions
		for (int i = 0; i < exceptions.length; i++) {
			exceptionDay = exceptions[i];
			addIntersectedException(result.dayExceptions, exceptionDay, other);
		}
		for (int i = 0; i < other.exceptions.length; i++) {
			exceptionDay = other.exceptions[i];
			addIntersectedException(result.dayExceptions, exceptionDay, this);
		}
		addIntersectedWorkWeekPeriods(result, this, other);
		result.addSentinelsAndMakeArray();
		return result;
	}

	/**
	 * Adds to {@code result} the dated work weeks of two concrete definitions. The
	 * timeline is split wherever a period of either side starts or ends, and each
	 * covered segment holds the intersection of both sides' effective weekdays. A
	 * segment without any common working time is a legal closure.
	 */
	static void addIntersectedWorkWeekPeriods(CalendarDefinition result, CalendarDefinition left,
			CalendarDefinition right) {
		List<WorkWeekPeriod> leftPeriods = left.getWorkWeekPeriods();
		List<WorkWeekPeriod> rightPeriods = right.getWorkWeekPeriods();
		TreeSet<Long> boundaries = new TreeSet<>();
		for (List<WorkWeekPeriod> periods : List.of(leftPeriods, rightPeriods))
			for (WorkWeekPeriod period : periods) {
				boundaries.add(period.getStart());
				boundaries.add(DateTime.nextDay(period.getEnd()));
			}
		Long start = null;
		for (Long next : boundaries) {
			if (start != null) {
				WorkWeekPeriod leftPeriod = selectWorkWeekPeriod(leftPeriods, start);
				WorkWeekPeriod rightPeriod = selectWorkWeekPeriod(rightPeriods, start);
				if (leftPeriod != null || rightPeriod != null) {
					WorkWeek days = new WorkWeek();
					for (int i = 0; i < WorkWeek.DAYS_IN_WEEK; i++)
						days.setWeekDay(i, left.weekDayIn(leftPeriod, i).intersectWith(right.weekDayIn(rightPeriod, i)));
					String name = leftPeriod == null ? rightPeriod.getName()
							: rightPeriod == null ? leftPeriod.getName()
							: leftPeriod.getName() + " / " + rightPeriod.getName();
					result.addOrReplaceWorkWeekPeriod(new WorkWeekPeriod(name, start, next - 1, days));
				}
			}
			start = next;
		}
	}

	/** The period's weekday, or the ordinary one when there is no period or it leaves the day unset. */
	private WorkDay weekDayIn(WorkWeekPeriod period, int day) {
		WorkDay result = period == null ? null : period.getWeekDay(day);
		return result == null ? week.getWeekDay(day) : result;
	}

	/**
	 * Adds a real {@code exception} intersected with the other calendar. Endpoint
	 * markers are not dates to intersect; the result adds its own markers. A single
	 * day intersects with the other calendar's day. A
	 * date range is intersected day by day, because the other calendar's day can
	 * be an undated week day whose bounds would otherwise cut the range back to
	 * its first day (issue #2387).  Consecutive days with identical hours are
	 * kept together as one range.
	 */
	static void addIntersectedException(java.util.Collection<WorkDay> target, WorkDay exception, CalendarDefinition other) {
		long start = exception.getStart();
		long end = exception.getEnd();
		if (isSentinel(exception)) return;
		if (end <= start) {
			target.add(exception.intersectWith(other.getWorkDay(start)));
			return;
		}
		WorkDay pending = null;
		for (long day = DateTime.dayFloor(start); day <= end; day = DateTime.nextDay(day)) {
			WorkDay single = new WorkDay(day, day);
			single.setWorkingHours(exception.getWorkingHours());
			WorkDay intersected = single.intersectWith(other.getWorkDay(day));
			if (pending != null && pending.getWorkingHours().equals(intersected.getWorkingHours())) {
				WorkDay extended = new WorkDay(pending.getStart(), day);
				extended.setWorkingHours(pending.getWorkingHours());
				pending = extended;
				continue;
			}
			if (pending != null) target.add(pending);
			pending = new WorkDay(day, day);
			pending.setWorkingHours(intersected.getWorkingHours());
		}
		if (pending != null) target.add(pending);
	}

	private transient boolean dirty;
	public boolean isDirty() {
		return dirty;
	}
	public void setDirty(boolean dirty) {
		this.dirty = dirty;
	}

	public String dump() {
		String result = "Calendar " + getName() + "\n";
		result += "weekdays\n";
		for (int i = 0; i < 7; i++) {
			result += "day[" + i +"]" + getWeekDay(i) +  "\n";
		}
		result += "There are " + exceptions.length + " exceptions\n";
		for (int j = 0; j < exceptions.length; j++) {
			result += "exception" + exceptions[j].toString();
		}
		return result;

	}

}
