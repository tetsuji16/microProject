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
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.configuration.Settings;
import com.microproject.i18n.Messages;
import com.microproject.util.DateTime;

/**
 * 
 */
public class WorkingHours implements Cloneable, Serializable {
	static final long serialVersionUID = 83888849333431L;
	private static final Logger logger = Logger.getLogger(WorkingHours.class.getName());
	/**
	 * milliseconds of work time in the day
	 */
	long duration = 0;

	WorkRange[] workRange;
	private static GregorianCalendar helper = DateTime.calendarInstance();;
	
	
	@Override
	public WorkingHours clone() {
		// Editable days keep their normal slot capacity, but a derived intersection can be wider.
		WorkingHours newOne = new WorkingHours(Math.max(Settings.CALENDAR_INTERVALS, workRange.length));
		for (int i = 0; i < workRange.length; i++) {
			if (workRange[i] == null)
				newOne.workRange[i] = null;
			else
				newOne.workRange[i] = workRange[i].clone();
		}
		newOne.duration = duration;
		return newOne;
	}
	
/** Create a new working hours by intersecting this one's ranges with another's.  Not that it's possible that the result has
 * up to twice as many ranges as normal in a worst case
 * @param other
 * @return
 */	
	WorkingHours intersectWith(WorkingHours other) {
		int thisIndex = 0;
		int otherIndex = 0;
		
		long start;
		long end;
		WorkRange thisRange;
		WorkRange otherRange;
		List<WorkRange> intersections = new ArrayList<>(Math.min(workRange.length, other.workRange.length));
		for(;;) {
			// check boundary conditions.  if one of the working hours is exhausted, then no more intersection
			if (thisIndex == workRange.length)
				break;
			if (otherIndex == other.workRange.length)
				break;
			
			thisRange = workRange[thisIndex];
			otherRange = other.workRange[otherIndex];
			if (thisRange == null || otherRange == null)
				break;
			
			
			// the start is always the maximum of the current ranges
			start = Math.max(thisRange.getStart(), otherRange.getStart());
			
			// the end is the minimum of the current ranges
			if (thisRange.getEnd() < otherRange.getEnd()) {
				end = thisRange.getEnd();
				thisIndex++;
			} else {
				end = otherRange.getEnd();
				otherIndex++;
			}
			if (end > start) //if the range is not degenerate, then there is an overlap
				try {
					intersections.add(new WorkRange(start,end));
				} catch (WorkRangeException e) {
					logger.log(Level.WARNING, "Failed to create intersected work range", e);
				}
		}
		// make a new working hours and use the work ranges that were generated
		WorkingHours result = new WorkingHours();
		result.workRange = intersections.toArray(WorkRange[]::new);
		result.initialize();
		return result;
		
	}
	
	synchronized private static long getHoursAndMinutes(Date date) {
		helper.setTime(date);
		// the date needs to be normalized for GMT.  because can wrap around, use modulus
		long timeZoneOffsetMinutes = helper.getTimeZone().getOffset(date.getTime()) / 60000L;
		long minutes = 60L *  (24 + helper.get(GregorianCalendar.HOUR_OF_DAY)) + helper.get(GregorianCalendar.MINUTE) - timeZoneOffsetMinutes;
		minutes = minutes % (24 * 60);
		return 60000L * minutes;
	}
	synchronized public static long hourTime(int hour) {
		helper.setTimeInMillis(0);
		helper.set(GregorianCalendar.HOUR_OF_DAY,hour);
		return helper.getTimeInMillis();
	}

	
	/**
	 * Used by importing, not the dialog box
	 * @param number
	 * @param start
	 * @param end
	 * @return
	 */public boolean setInterval(int number, Date start, Date end) {
		if (start == null || end == null)
			return false;
		
		try {
			setInterval(number,getHoursAndMinutes(start),getHoursAndMinutes(end));
			return true;
		} catch (WorkRangeException e) {
			logger.log(Level.WARNING, "Failed to set working interval from dates", e);
			return false;
		}
		
	}
	/**
	 * Set an interval.  Start and end must be on 1/1/70 and must have their hours set using a GregorianCalendar
	 * to avoid daylight savings issues.
	 * @param number - Range number 0 up to Settings.CALENDAR_INTERVALS -1.  Currently range is 0-4
	 * @param start - start time.  A value of -1 signifies that this range is null
	 * @param end - end time.  If end time is 0, it is treated as midnight the next day
	 * @throws WorkRangeException
	 */
	public void setInterval(int number, long start, long end) throws WorkRangeException {
		if (start == -1 || end == -1)
			workRange[number] = null;
		else {
			GregorianCalendar cal = DateTime.calendarInstance();
			cal.setTimeInMillis(end);
			// A midnight end means the next midnight, but an end already expressed
			// as the next day must not gain another 24 hours.
			if (end <= start && cal.get(GregorianCalendar.HOUR_OF_DAY) == 0 && cal.get(GregorianCalendar.MINUTE) == 0) {
				cal.add(GregorianCalendar.HOUR_OF_DAY,24);
				end = cal.getTimeInMillis();
			}
			workRange[number] = new WorkRange(start,end);			
		}
			
		initialize();
	}
	
	
	public WorkRange getInterval(int number){
	    return workRange[number];
	}
	
	public List<WorkRange> getIntervals(){
	    return Arrays.asList(workRange);
	}
	
	
	/**
	 * 
	 */
	public WorkingHours() {
		this(Settings.CALENDAR_INTERVALS);
	}

	private WorkingHours(int capacity) {
		workRange = new WorkRange[capacity];
	}

	/**
	 * Restores slots in a saved effective assignment calendar, not an editable day.
	 * Two ordered sets of at most N disjoint work ranges can overlap in at most 2N-1 ranges.
	 */
	public static WorkingHours forSavedIntersection(int ranges) {
		if (ranges < 0 || ranges > 2L * Settings.CALENDAR_INTERVALS - 1L)
			throw new IllegalArgumentException("Invalid intersection range count: " + ranges);
		return new WorkingHours(Math.max(Settings.CALENDAR_INTERVALS, ranges));
	}
	
	/**
	 * Validate that the work ranges do not overlap
	 * @param range
	 * @return
	 */
	void validate() throws WorkRangeException {
		boolean foundNull = false;
		
		// check for gaps first
		for (int i = 0; i < workRange.length - 1; i++) {
			if (workRange[i] == null) {
				foundNull = true;
			} else {
				if (foundNull)
					throw new WorkRangeException(Messages.getString("WorkRangeException.RangeIncomplete"));
			}
			
		}
		for (int i = 0; i < workRange.length - 1; i++) {
			for (int j = i+1; j < workRange.length; j++) {
				if (workRange[i] != null && !workRange[i].isBefore(workRange[j]))
					throw new WorkRangeException(Messages.getString("WorkRangeException.RangesMustBeOrdered"));
			}
		}
		initialize();
	}
	
	/**
	 * @return Returns the workTime.
	 */
	public long getDuration() {
		return duration;
	}

	
	void initialize() {
		duration = 0;
		for (int i =0; i <workRange.length; i++) {
			if (workRange[i] != null)
				duration += workRange[i].calcWorkingHours();
		}
	}
 	
	public void setNonWorking() {
		// Clear the ranges as well as the cached duration.  Keeping the ranges
		// left hasHours() and calcWorkTimeAfter() reporting work for a day that
		// is meant to be non-working (issue #1857).
		Arrays.fill(workRange, null);
		duration = 0;
	}


	/**
	 * Calculates the time of day at which the given work has been done.
	 * Where one range ends exactly there and another follows, both the end of the
	 * earlier range and the start of the next one stand for that point (#3174).
	 * @param work Work time counted from the start of the day
	 * @param useSooner True for the end of the earlier range, false for the start of the next one
	 * @return Time of day, or -1 if the day does not hold that much work
	 */
	public long calcTimeAtWork(long work, boolean useSooner) {
		if (work < 0)
			return -1;
		long done = 0;
		long end = -1;
		for (int i =0; i <workRange.length; i++) {
			if (workRange[i] != null) {
				long next = done + workRange[i].calcWorkingHours();
				if (work < next || (useSooner && work == next)) {
					return (workRange[i].getStart() + (work - done));
				}
				done = next;
				end = workRange[i].getEnd();
			}
		}
		return work == done ? end : -1; // nothing follows the last range
	}


	/**
	 * Calculate how much work time is remaining after the given time. 
	 * @param time
	 * @return
	 */
	public long calcWorkTimeAfter(long time) {
		long work = 0;
		for (int i =0; i <workRange.length; i++) {
			if (workRange[i] != null) {
				if (workRange[i].getEnd() > time)
					work += (workRange[i].getEnd() - Math.max(time,workRange[i].getStart()));
			}
		}
		return work;
	}
	
	/**
	 * @param date
	 * @return
	 */
	public long calcWorkTimeBefore(long time) {
		return duration - calcWorkTimeAfter(time);
	}
	
	public long calcWorkTime(long time, boolean after) {
		return after ? calcWorkTimeAfter(time) : calcWorkTimeBefore(time);
	}

	public String toString() {
		String result = "WorkingHours\n";
		for (int i =0; i <workRange.length; i++) {
			if (workRange[i] != null) {
				if (result.length() != 0)
					result += "\n";
				result +="Range " + i + " - " + workRange[i]; 
			}
		}
		return result;
	}
	private static final class DefaultHolder {
		static final WorkingHours INSTANCE = create();
		private static WorkingHours create() {
			WorkingHours hours = new WorkingHours();
			try {
				Calendar cal = DateTime.calendarInstance();
				cal.setTimeInMillis(0);
				cal.set(Calendar.HOUR_OF_DAY,8);
				long start = cal.getTimeInMillis();
				cal.set(Calendar.HOUR_OF_DAY,12);
				long end = cal.getTimeInMillis();

				hours.setInterval(0,start, end);

				cal.set(Calendar.HOUR_OF_DAY,13);
				start = cal.getTimeInMillis();
				cal.set(Calendar.HOUR_OF_DAY,17);
				end = cal.getTimeInMillis();
				hours.setInterval(1,start, end);
			} catch (WorkRangeException e) {
				logger.log(Level.WARNING, "Failed to build default working hours", e);
			}
			return hours;
		}
	}

	/**
	 * Returns a copy of the application default working hours.  The stored
	 * instance is shared by the whole application, so handing it out directly
	 * let any caller's in-place edit (setInterval/setNonWorking) change the
	 * default working time for every project (issue #1857).
	 */
	public static WorkingHours getDefault() {
		return DefaultHolder.INSTANCE.clone();
	}

	private static final class NonStopHolder {
		static final WorkingHours INSTANCE = create();
		private static WorkingHours create() {
			WorkingHours hours = new WorkingHours();
			try {
				Calendar cal = DateTime.calendarInstance();
				cal.setTimeInMillis(0);
				cal.set(Calendar.HOUR_OF_DAY,0);
				long start = cal.getTimeInMillis();

				hours.setInterval(0,start, start);
			} catch (WorkRangeException e) {
				logger.log(Level.WARNING, "Failed to build nonstop working hours", e);
			}
			return hours;
		}
	}

	/** Returns a copy for the same reason as {@link #getDefault()}. */
	public static WorkingHours getNonStop() {
		return NonStopHolder.INSTANCE.clone();
	}

	
	public boolean equals(Object arg0) {
		return arg0 instanceof WorkingHours other && Arrays.equals(workRange, other.workRange);
	}

	@Override
	public int hashCode() {
		return java.util.Arrays.hashCode(workRange);
	}
	
	public boolean hasHours() {
		// Query only: must not mutate duration (see issue #156). Callers rely on
		// duration to decide whether a day is working; zeroing it here corrupted
		// the cached working time and, via the shared default WorkDay singleton,
		// the app-wide default calendar.
		for (int i =0; i <workRange.length; i++) {
			if (workRange[i] != null)
				return true;
		}
		return false;
	}
}
