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
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.ref.ReferenceQueue;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;


import com.microproject.configuration.CircularDependencyException;
import com.microproject.node.Node;
import com.microproject.node.hierarchy.NodeHierarchy;
import com.microproject.options.CalendarOption;
import com.microproject.model.key.HasCommonKeyImpl;
import com.microproject.i18n.Messages;
import com.microproject.util.DateTime;
import com.microproject.util.WeakIdentityReference;
import com.microproject.transaction.ProjectMutationState;
/**
 * Calendar functions
 */
public class WorkingCalendar implements WorkCalendar,  Serializable, Comparable<Object> {
	static final long serialVersionUID = 27738049223431L;
	private static final Logger logger = Logger.getLogger(WorkingCalendar.class.getName());
	private int fixedId = 0;
	public static final WorkingCalendar INVALID_INTERSECTION_CALENDAR = new WorkingCalendar();

// Calendar users own their calendars, not the other way around. In particular the
	// static default calendar must not keep every project ever created or read alive.
	@com.microproject.transaction.ModelMemento.BackReferences
	private transient Set<WeakIdentityReference<HasCalendar>> objectsUsing;
	@com.microproject.transaction.ModelMemento.CommandState
	private transient ReferenceQueue<HasCalendar> clearedUsers;

	public final Set<HasCalendar> getObjectsUsing() {
		return ProjectMutationState.coordinated(() -> {
			Set<HasCalendar> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
			if (objectsUsing != null) {
				WeakIdentityReference.prune(objectsUsing, clearedUsers);
				// A memento may restore a reference whose referent has since disappeared.
				objectsUsing.removeIf(reference -> {
					HasCalendar user = reference.get();
					if (user == null) return true;
					snapshot.add(user);
					return false;
				});
			}
			return Collections.unmodifiableSet(snapshot);
		});
	}
	public void addObjectUsing(HasCalendar cal) {
		ProjectMutationState.coordinated(() -> {
			if (objectsUsing == null) objectsUsing = new HashSet<>();
			if (clearedUsers == null) clearedUsers = new ReferenceQueue<>();
			WeakIdentityReference.prune(objectsUsing, clearedUsers);
			objectsUsing.add(new WeakIdentityReference<>(cal, clearedUsers));
			CalendarAdmission.recordUse(this, cal);
		});
	}
	public void removeObjectUsing(HasCalendar cal) {
		ProjectMutationState.coordinated(() -> {
			if (objectsUsing != null) {
				WeakIdentityReference.prune(objectsUsing, clearedUsers);
				objectsUsing.remove(new WeakIdentityReference<>(cal, null));
			}
		});
	}

	/** Compares persisted local calendar data, excluding caches and object identity. */
	public boolean hasSameDefinition(WorkingCalendar other) {
		if (other == null || baseCalendar != other.baseCalendar || !java.util.Objects.equals(getName(), other.getName()))
			return false;
		CalendarDefinition left = differences;
		CalendarDefinition right = other.differences;
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++)
			if (!sameWorkDay(left.getWeekDay(day), right.getWeekDay(day))) return false;
		if (!sameWorkDays(left.getLocalExceptionDays(), right.getLocalExceptionDays())) return false;
		if (!sameWorkWeekPeriods(left.getWorkWeekPeriods(), right.getWorkWeekPeriods())) return false;
		return sameRecurringExceptions(left.getRecurringExceptions(), right.getRecurringExceptions());
	}

	static boolean sameWorkDays(WorkDay[] left, WorkDay[] right) {
		if (left.length != right.length) return false;
		for (int i = 0; i < left.length; i++) if (!sameWorkDay(left[i], right[i])) return false;
		return true;
	}

	static boolean sameWorkDay(WorkDay left, WorkDay right) {
		if (left == right) return true;
		return left != null && right != null && left.getStart() == right.getStart() && left.getEnd() == right.getEnd()
			&& java.util.Objects.equals(left.getDescription(), right.getDescription())
			&& java.util.Objects.equals(left.getWorkingHours(), right.getWorkingHours());
	}

	static boolean sameWorkWeekPeriods(List<WorkWeekPeriod> left, List<WorkWeekPeriod> right) {
		if (left.size() != right.size()) return false;
		for (int i = 0; i < left.size(); i++) {
			WorkWeekPeriod first = left.get(i), second = right.get(i);
			if (first.getStart() != second.getStart() || first.getEnd() != second.getEnd()
					|| !java.util.Objects.equals(first.getName(), second.getName())) return false;
			for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++)
				if (!sameWorkDay(first.getWeekDay(day), second.getWeekDay(day))) return false;
		}
		return true;
	}

	static boolean sameRecurringExceptions(List<RecurringCalendarException> left,
		List<RecurringCalendarException> right) {
		if (left.size() != right.size()) return false;
		for (int i = 0; i < left.size(); i++) {
			RecurringCalendarException first = left.get(i), second = right.get(i);
			if (!sameWorkDay(first.getTemplate(), second.getTemplate())) return false;
			CalendarRecurrence a = first.getRecurrence(), b = second.getRecurrence();
			if (a.getPattern() != b.getPattern() || a.getEndMode() != b.getEndMode()
					|| a.getStartDate() != b.getStartDate() || a.getFinishDate() != b.getFinishDate()
					|| a.getOccurrenceCount() != b.getOccurrenceCount() || a.getFrequency() != b.getFrequency()
					|| a.isWorkingDaysOnly() != b.isWorkingDaysOnly() || !a.getWeekdays().equals(b.getWeekdays())
					|| a.isRelative() != b.isRelative() || a.getOrdinal() != b.getOrdinal()
					|| a.getWeekday() != b.getWeekday() || a.getMonth() != b.getMonth()
					|| a.getDayOfMonth() != b.getDayOfMonth()) return false;
		}
		return true;
	}

	void invalidateConcreteInstance() {
		concrete = null;
	}

	private transient HasCommonKeyImpl hasKey = new HasCommonKeyImpl(true,this); //true if calendars aren't internal
	private WorkingCalendar() { // for static
		super();
	}
	public boolean equals(Object arg0) {
		return (this == arg0);
	}

	@Override
	public int hashCode() {
		// equals() is identity-based (this == arg0), so the hash code is the
		// identity hash as well (issue #177).
		return System.identityHashCode(this);
	}
	public static WorkingCalendar getInstance() {
		return new WorkingCalendar();
	}

	public static WorkingCalendar getInstanceBasedOn(WorkCalendar base) {
		WorkingCalendar cal = getInstance();
		try {
			cal.setBaseCalendar(base);
		} catch (CircularDependencyException e) {
			throw impossibleCircularDependency(e);
		}
		return cal;
	}
	public static WorkingCalendar getStandardBasedInstance() {
		WorkingCalendar cal = getInstance();
		try {
			cal.setBaseCalendar(WorkingCalendar.getStandardInstance());
		} catch (CircularDependencyException e) {
			throw impossibleCircularDependency(e);
		}
		return cal;
	}

	public Object clone() throws CloneNotSupportedException {
		WorkingCalendar cal = (WorkingCalendar)super.clone();
		cal.setName(getName());
		return cal;
	}

	/** Returns an isolated copy of this calendar and its complete base definition. */
	public WorkingCalendar copyForBaselineSnapshot() {
		java.util.Set<WorkingCalendar> path = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		validateBaselineCalendarGraph(this, path);
		WorkingCalendar copy = getInstance();
		copy.setName(getName());
		copy.fixedId = fixedId;
		copy.baseCalendar = null;
		try {
			// This copy has no base calendar, so its full effective definition must
			// be authoritative differences. A concrete-only cache would be lost on
			// invalidation and is not what calendar serialization reads.
			copy.differences = getConcreteInstance().clone();
		} catch (CloneNotSupportedException exception) {
			throw new IllegalStateException("Unable to copy baseline calendar rules", exception);
		}
		copy.concrete = null;
		return copy;
	}

	private static void validateBaselineCalendarGraph(WorkingCalendar source,
		java.util.Set<WorkingCalendar> path) {
		if (!path.add(source)) throw new IllegalStateException("Calendar inheritance cycle in baseline profile");
		if (source.baseCalendar instanceof WorkingCalendar base)
			validateBaselineCalendarGraph(base, path);
		else if (source.baseCalendar != null)
			throw new IllegalStateException("Unsupported baseline calendar base: "
				+ source.baseCalendar.getClass().getName());
		path.remove(source);
	}


	// Only the live paste operation proves ownership. Do not infer it from a name,
	// an archive ID, or a calendar's absence from the global registry.
	private transient java.lang.ref.WeakReference<com.microproject.model.task.Project> taskDocument;

	public boolean isTaskCopyFor(com.microproject.model.task.Project document) {
		return document != null && taskDocument != null && taskDocument.get() == document;
	}

	/** Copies transferable task calendars, including private bases, without global registration. */
	public static Map<WorkingCalendar, WorkingCalendar> copyTaskCalendarDefinitions(
		Iterable<WorkingCalendar> sources, com.microproject.model.task.Project destination) {
		Map<WorkingCalendar, WorkingCalendar> copies = new IdentityHashMap<>();
		Set<WorkingCalendar> path = Collections.newSetFromMap(new IdentityHashMap<>());
		for (WorkingCalendar source : sources) copyTaskCalendar(source, copies, path);
		var owner = new java.lang.ref.WeakReference<>(java.util.Objects.requireNonNull(destination));
		for (WorkingCalendar copy : copies.values()) copy.taskDocument = owner;
		return copies;
	}

	private static WorkingCalendar copyTaskCalendar(WorkingCalendar source,
		Map<WorkingCalendar, WorkingCalendar> copies, Set<WorkingCalendar> path) {
		if (copies.containsKey(source)) return copies.get(source);
		if (!path.add(source) || source == INVALID_INTERSECTION_CALENDAR)
			throw new IllegalArgumentException("Unsupported task calendar inheritance");
		WorkingCalendar copy = source.makeScratchCopy();
		if (source.baseCalendar instanceof WorkingCalendar base)
			copy.baseCalendar = copyTaskCalendar(base, copies, path);
		else if (source.baseCalendar != null)
			throw new IllegalArgumentException("Unsupported task base calendar");
		copies.put(source, copy);
		path.remove(source);
		return copy;
	}

	public WorkingCalendar makeScratchCopy() {
		WorkingCalendar newOne = null;
		try {
			newOne = new WorkingCalendar();
			newOne.baseCalendar = baseCalendar;
			newOne.setName(getName());
			newOne.differences = differences.clone();
		} catch (CloneNotSupportedException e) {
			throw new IllegalStateException("Calendar definition should be cloneable", e);
		}
		return newOne;
	}


    public long getId() {
        return hasKey.getId();
    }
    public void setId(long id) {
        hasKey.setId(id);
    }
    public long getUniqueId() {
        return hasKey.getUniqueId();
    }
    public void setUniqueId(long id) {
        hasKey.setUniqueId(id);
    }


	public void assignFrom(WorkingCalendar source) {
		baseCalendar = source.baseCalendar;
		if (!java.util.Objects.equals(source.getName(), getName())) {
			setName(source.getName());
		}
		differences = source.differences;
		invalidateConcreteInstance();
	}

	private WorkCalendar baseCalendar = null;
	private CalendarDefinition differences = new CalendarDefinition();

	public WorkDay[] getExceptionDays() { // get day exceptions in derived cal
		return differences.getLocalExceptionDays();
	}
	/**
	 * @return Returns the name.
	 */
	public String getName() {
		return hasKey.getName();
	}
	/**
	 * @param name The name to set.
	 */
	public void setName(String name) {
		hasKey.setName(name);
	}
	public void addOrReplaceException(WorkDay exceptionDay) {
		exceptionDay.initialize(); // make sure cached duration is set
		differences.addOrReplaceException(exceptionDay);
		invalidateConcreteInstance();
	}

	public void removeException(WorkDay exceptionDay) {
		differences.dayExceptions.remove(exceptionDay); // remove any existing
		invalidateConcreteInstance();
	}

	/** Returns local named exception recurrence rules, not their expanded occurrences. */
	public ArrayList<RecurringCalendarException> getRecurringExceptions() {
		var exceptions = differences.getRecurringExceptions();
		ArrayList<RecurringCalendarException> result = new ArrayList<>(exceptions.size());
		for (RecurringCalendarException exception : exceptions) result.add(exception.clone());
		return result;
	}

	/** Returns inherited and local recurrence rules in effect. */
	public ArrayList<RecurringCalendarException> getEffectiveRecurringExceptions() {
		var exceptions = getConcreteInstance().getRecurringExceptions();
		ArrayList<RecurringCalendarException> result = new ArrayList<>(exceptions.size());
		for (RecurringCalendarException exception : exceptions) result.add(exception.clone());
		return result;
	}

	public void addOrReplaceRecurringException(RecurringCalendarException exception) {
		if (exception == null) throw new NullPointerException("exception");
		differences.addOrReplaceRecurringException(exception);
		invalidate();
	}

	public void removeRecurringException(RecurringCalendarException exception) {
		if (exception == null) return;
		differences.removeRecurringException(exception);
		invalidate();
	}

	/** Returns this calendar's local dated work-week overrides. */
	public ArrayList<WorkWeekPeriod> getWorkWeekPeriods() {
		var periods = differences.getWorkWeekPeriods();
		ArrayList<WorkWeekPeriod> result = new ArrayList<>(periods.size());
		for (WorkWeekPeriod period : periods) result.add(period.clone());
		return result;
	}

	/** Returns inherited and local dated work-week patterns in effect. */
	public ArrayList<WorkWeekPeriod> getEffectiveWorkWeekPeriods() {
		var periods = getConcreteInstance().getWorkWeekPeriods();
		ArrayList<WorkWeekPeriod> result = new ArrayList<>(periods.size());
		for (WorkWeekPeriod period : periods) result.add(period.clone());
		return result;
	}

	public void addOrReplaceWorkWeekPeriod(WorkWeekPeriod period) {
		if (period == null) throw new NullPointerException("period");
		for (WorkWeekPeriod existing : differences.getWorkWeekPeriods()) {
			if (!existing.hasSameRange(period)
					&& existing.getStart() <= period.getEnd() && period.getStart() <= existing.getEnd())
				throw new IllegalArgumentException("Work week date ranges must not overlap");
		}
		differences.addOrReplaceWorkWeekPeriod(period);
		invalidate();
	}

	public void removeWorkWeekPeriod(WorkWeekPeriod period) {
		if (period == null) return;
		differences.removeWorkWeekPeriod(period);
		invalidate();
	}


/**
 * This function will return a concrete calendar instance.  That is, one for which the days are already merged
 * @return concrete instance
 */
	private transient CalendarDefinition concrete = null;

	public CalendarDefinition getConcreteInstance() {
		if (concrete == null) {
			WorkCalendar base = baseCalendar;
			concrete = new CalendarDefinition(base == null ? null : base.getConcreteInstance(),differences);
		}
		return concrete;
	}

	public void invalidate() {
		invalidateConcreteInstance();
		CalendarService.getInstance().invalidateDerivedConcrete(this);
		CalendarService.getInstance().invalidate(this);
	}


	/**
	 * @return Returns the baseCalendar.
	 */
	public WorkCalendar getBaseCalendar() {
		return baseCalendar;
	}

/**
 * Test for ciruclar dependency
 */
	public boolean dependsOn(WorkCalendar cal) {
		if (this == cal)
			return true;
		WorkCalendar base = getBaseCalendar();
		if (base == null)
			return false;
		return base.dependsOn(cal);
	}
	/**
	 * @param baseCalendar The baseCalendar to set.
	 */
	public void setBaseCalendar(WorkCalendar baseCalendar) throws CircularDependencyException {
		CircularDependencyException[] failure = { null };
		ProjectMutationState.coordinated(() -> {
			if (baseCalendar != null && baseCalendar.dependsOn(this)) {
				failure[0] = new CircularDependencyException(Messages.getString("Calendar.ExceptionCircular"));
				return;
			}
			this.baseCalendar = baseCalendar;
			invalidateConcreteInstance();
			if (baseCalendar != null) CalendarService.getInstance().registerDerivedCalendar(this);
		});
		if (failure[0] != null) throw failure[0];
	}

	public void changeBaseCalendar(WorkCalendar baseCalendar) throws CircularDependencyException {
		setBaseCalendar(baseCalendar);
	}


	/**
	 * @param dayNum
	 * @return
	 */
	public WorkDay getWeekDay(int dayNum) {
		return differences.week.getWeekDay(dayNum);
	}

	public WorkDay getDerivedWeekDay(int dayNum) {
		WorkDay day = differences.week.getWeekDay(dayNum);
		if (day == null && baseCalendar != null)
			day = ((WorkingCalendar)baseCalendar).getDerivedWeekDay(dayNum);
		return day;
	}

	/**
	 * @param dayNum
	 * @param day
	 */
	public void setWeekDay(int dayNum, WorkDay day) {
		differences.week.setWeekDay(dayNum, day);
	}

	/**
	 * @param day
	 */
	public void setWeekDays(WorkDay day) {
		differences.week.setWeekDays(day);
	}

	/**
	 * @param day
	 */
	public void setWeekends(WorkDay day) {
		differences.week.setWeekends(day);
	}



	public long add(long date, long duration, boolean useSooner) {
		return getConcreteInstance().add(date,duration,useSooner);
	}
	public long compare(long laterDate, long earlierDate, boolean elapsed) {
		return getConcreteInstance().compare(laterDate,earlierDate,elapsed);
	}

	public long adjustInsideCalendar(long date, boolean useSooner) {
		return getConcreteInstance().adjustInsideCalendar(date,useSooner);
	}


	public String getCategory() {
		return CALENDAR_CATEGORY;
	}
	public String toString() {
		return getName();
	}

	private static WorkingCalendar standardInstance = null;
	private static WorkingCalendar defaultInstance = null;

	// Issue #227/#268: the standard calendar singletons (base/default/24h/nightshift) are
	// created via HasCommonKeyImpl(local, this), which mints from LocalSession.localSeed
	// (a persistent per-JVM counter). That minted id was serialized into the .pod and
	// changed on every load, causing non-deterministic (drifting) round-trip output.
	// These singletons already carry a fixedId (0..3); assign a deterministic negative
	// uniqueId range so their identity never drifts and never collides with real
	// (positive) object ids.
	private static final long STANDARD_CALENDAR_UNIQUE_ID_BASE = -1_000_000L;

	static synchronized WorkingCalendar getStandardInstance() {
		if (standardInstance != null)
			return standardInstance;

		standardInstance = WorkingCalendar.getInstance();
		WorkDay nonWorking = null;
		WorkDay working = null;
		nonWorking = new WorkDay();
		working = new WorkDay();
		nonWorking.getWorkingHours().setNonWorking();

		try {
			working.getWorkingHours().setInterval(0,hourTime(8), hourTime(12));
			working.getWorkingHours().setInterval(1,hourTime(13), hourTime(17));
		} catch (WorkRangeException e) {
			logger.log(Level.WARNING, "Failed to build standard working calendar", e);
		}


		standardInstance.setWeekends(nonWorking);
		standardInstance.setWeekDays(working); // 8 hours

		standardInstance.setName("default base");
		standardInstance.setUniqueId(STANDARD_CALENDAR_UNIQUE_ID_BASE); // deterministic identity (issue #227/#268)
		return standardInstance;

	}
	static synchronized WorkingCalendar getDefaultInstance() {
		if (defaultInstance != null)
			return defaultInstance;


		defaultInstance = getStandardBasedInstance();
		defaultInstance.setName(Messages.getString("Calendar.Standard"));
		defaultInstance.setFixedId(1);
		defaultInstance.setUniqueId(STANDARD_CALENDAR_UNIQUE_ID_BASE - 1); // deterministic identity (issue #227/#268)
		CalendarService.getInstance().add(defaultInstance);

		get24HoursInstance();
		getNightShiftInstance();

		return defaultInstance;
	}
	private static WorkingCalendar _24HoursInstance = null;
	static synchronized WorkingCalendar get24HoursInstance() {
		if (_24HoursInstance != null)
			return _24HoursInstance;
		_24HoursInstance = getStandardBasedInstance();
		WorkDay working = null;
		working = new WorkDay();
		try {
			working.getWorkingHours().setInterval(0,hourTime(0), hourTime(0));
		} catch (WorkRangeException e) {
			logger.log(Level.WARNING, "Failed to build 24 hour working calendar", e);
		}


		_24HoursInstance.setWeekends(working);
		_24HoursInstance.setWeekDays(working);

		_24HoursInstance.setName(Messages.getString("Calendar.24Hours"));
		_24HoursInstance.setFixedId(2);
		_24HoursInstance.setUniqueId(STANDARD_CALENDAR_UNIQUE_ID_BASE - 2); // deterministic identity (issue #227/#268)
		CalendarService.getInstance().add(_24HoursInstance); // put standard calendar in list
		return _24HoursInstance;
	}

	private static WorkingCalendar nightShiftInstance = null;
	static synchronized WorkingCalendar getNightShiftInstance() {
		if (nightShiftInstance != null)
			return nightShiftInstance;
		nightShiftInstance = WorkingCalendar.getStandardBasedInstance();
		WorkDay nonWorking = null;
		WorkDay working = null;
		nonWorking = new WorkDay();
		working = new WorkDay();
		nonWorking.getWorkingHours().setNonWorking();

		nightShiftInstance.setWeekDay(Calendar.SUNDAY-1,null); // will revert to overall default for sunday which is not working

		WorkDay monday = new WorkDay();
		try {
			monday.getWorkingHours().setInterval(0,hourTime(23), hourTime(0));
		} catch (WorkRangeException e) {
			logger.log(Level.WARNING, "Failed to build night shift Monday calendar", e);
		}
		nightShiftInstance.setWeekDay(Calendar.MONDAY-1,monday);

		try {
			working.getWorkingHours().setInterval(0,hourTime(0), hourTime(3));
			working.getWorkingHours().setInterval(1,hourTime(4), hourTime(8));
			working.getWorkingHours().setInterval(2,hourTime(23), hourTime(0));
		} catch (WorkRangeException e) {
			logger.log(Level.WARNING, "Failed to build night shift weekday calendar", e);
		}
		nightShiftInstance.setWeekDay(Calendar.TUESDAY-1,working);
		nightShiftInstance.setWeekDay(Calendar.WEDNESDAY-1,working);
		nightShiftInstance.setWeekDay(Calendar.THURSDAY-1,working);
		nightShiftInstance.setWeekDay(Calendar.FRIDAY-1,working);

		WorkDay saturday = new WorkDay();
		try {
			saturday.getWorkingHours().setInterval(0,hourTime(0), hourTime(3));
			saturday.getWorkingHours().setInterval(1,hourTime(4), hourTime(8));
		} catch (WorkRangeException e) {
			logger.log(Level.WARNING, "Failed to build night shift Saturday calendar", e);
		}
		nightShiftInstance.setWeekDay(Calendar.SATURDAY-1,saturday);

		nightShiftInstance.setName(Messages.getString("Calendar.NightShift"));
		nightShiftInstance.setFixedId(3);
		nightShiftInstance.setUniqueId(STANDARD_CALENDAR_UNIQUE_ID_BASE - 3); // deterministic identity (issue #227/#268)

		CalendarService.getInstance().add(nightShiftInstance); // put night shift calendar in list
		return nightShiftInstance;
	}

	private static long hourTime(int hour) {
		return WorkingHours.hourTime(hour);
	}

	public String dump() {
		StringBuilder result = new StringBuilder("Calendar ").append(getName()).append("\nweekdays\n");
		for (int i = 0; i < 7; i++) {
			result.append("day[").append(i).append("]").append(getWeekDay(i)).append("\n");
		}
		result.append("There are ").append(differences.dayExceptions).append(" exceptions\n");
		for (WorkDay exception : differences.dayExceptions) {
			result.append("exception").append(exception.toString());
		}
		return result.toString();

	}



	private static WorkDay getDay(Collection<WorkDay> collection, long day) {
		Date date = new Date(day);
		for (WorkDay current : collection) {
			if (current.compareTo(date) == 0) {
				return current;
			}
		}
		return null;
	}

	DayDescriptor getMonthDayDescriptor(long date) {
		DayDescriptor descriptor = new DayDescriptor();
		int dayNum = CalendarDefinition.getDayOfWeek(date);
		descriptor.workDay = getDay(differences.dayExceptions,date); // is this day modified in derived calendar?
		descriptor.modified = descriptor.workDay != null;

		// Resolve date-specific overrides before ordinary weekday settings so
		// ranged exceptions and dated Work Weeks paint the same state that drives
		// schedule calculations.
		if (descriptor.workDay == null && hasDateSpecificCalendarRules()) {
			descriptor.workDay = getConcreteInstance().getDateSpecificWorkDay(date);
			descriptor.modified = descriptor.workDay != null;
		}

		if (descriptor.workDay == null)
			descriptor.workDay = differences.week.getWeekDay(dayNum); // try difference week day

		if (descriptor.workDay == null) // return week day
			descriptor.workDay = getConcreteInstance().week.getWeekDay(CalendarDefinition.getDayOfWeek(date));
		return descriptor;
	}

	private boolean hasDateSpecificCalendarRules() {
		if (!differences.getWorkWeekPeriods().isEmpty() || !differences.dayExceptions.isEmpty()
				|| !differences.getRecurringExceptions().isEmpty()) return true;
		return baseCalendar instanceof WorkingCalendar base && base.hasDateSpecificCalendarRules();
	}

	DayDescriptor getWeekDayDescriptor(int dayNum) {
		dayNum -=1; // SUNDAY is 1, so need to subtract 1
		DayDescriptor descriptor = new DayDescriptor();
		WorkDay override = differences.week.getWeekDay(dayNum);

		descriptor.modified = override != null;
		// Keep the weekday override as the effective value.  Replacing it with
		// the concrete base day made the calendar dialog display MSP weekday
		// exceptions as if they used the base calendar.
		descriptor.workDay = override != null ? override : getConcreteInstance().week.getWeekDay(dayNum);
		return descriptor;
	}

	void makeDefaultDay(long date) {
		WorkDay day = getDay(differences.dayExceptions,date);
		if (day != null)
			differences.dayExceptions.remove(day);
		invalidateConcreteInstance();
	}

	void makeDefaultWeekDay(int dayNum) {
		dayNum -=1; // SUNDAY is 1, so need to subtract 1
		differences.week.setWeekDay(dayNum,null);
		invalidateConcreteInstance();
	}

	void setDayNonWorking(long date) {
		WorkDay day = new WorkDay(date,date);
		addOrReplaceException(day);
	}

	void setWeekDayNonWorking(int dayNum) {
		dayNum -=1; // SUNDAY is 1, so need to subtract 1
		WorkDay day = new WorkDay();
		differences.week.setWeekDay(dayNum,day);
		invalidateConcreteInstance();
	}

	void setDayWorkingHours(long date, WorkingHours workingHours) throws WorkRangeException{
		workingHours.validate();
		WorkDay day = new WorkDay(date,date);
		day.setWorkingHours(workingHours);
		addOrReplaceException(day);
	}
	void setWeekDayWorkingHours(int dayNum, WorkingHours workingHours) throws WorkRangeException{
		dayNum -=1; // SUNDAY is 1, so need to subtract 1
		workingHours.validate();
		WorkDay day = new WorkDay();
		day.setWorkingHours(workingHours);
		differences.week.setWeekDay(dayNum,day);
		invalidateConcreteInstance();
	}

	String serializedName=""; // non transient version of name for serialization
	private void writeObject(ObjectOutputStream s) throws IOException {
		serializedName = getName();
		WorkCalendar originalBase = baseCalendar;
		if (baseCalendar == CalendarService.getInstance().getStandardInstance()) // don't serialize default base. treat it as null
			baseCalendar = null;
		try {
			s.defaultWriteObject();
			hasKey.serialize(s);
		} finally {
			baseCalendar = originalBase; // restore even when the write fails mid-save
		}
	}
	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    s.defaultReadObject();
	    hasKey=HasCommonKeyImpl.deserialize(s,this);
	    if (serializedName == null)
	    	serializedName = "";
	    setName(serializedName);
	    if (baseCalendar == null)
	    	baseCalendar = CalendarService.getInstance().getStandardInstance();
	    CalendarService.getInstance().add(this);
	}

	public boolean isBaseCalendar() {
		return baseCalendar == getStandardInstance();
	}

	public final int getFixedId() {
		return fixedId;
	}
	public final void setFixedId(int fixedId) {
		this.fixedId = fixedId;
	}
	public static ArrayList<WorkingCalendar> extractCalendars(Collection<? extends HasCalendar> collection) {
		ArrayList<WorkingCalendar> list = new ArrayList<>(collection.size());
		for (HasCalendar hasCalendar : collection) {
			WorkingCalendar cal = (WorkingCalendar) hasCalendar.getWorkCalendar();
			if (cal != null)
				list.add(cal);
		}
		list.sort(null);
		return list;
	}

	public static ArrayList<WorkingCalendar> extractCalendars(NodeHierarchy hierarchy) {
		ArrayList<HasCalendar> list = new ArrayList<>();
		hierarchy.visitAll(arg0 -> {
			if (arg0 != null) {
				Object impl = ((Node) arg0).getImpl();
				if (impl instanceof HasCalendar hasCalendar)
					list.add(hasCalendar);
			}
		});
		return WorkingCalendar.extractCalendars(list);
	}

	public int compareTo(Object arg0) {
		if (arg0 == null)
			return 1;
		if (arg0 instanceof WorkingCalendar calendar)
			return getName().compareTo(calendar.getName());
		return -1;
	}

	public void notifyChanged() {
		invalidateConcreteInstance();
	}
	public boolean isInvalid() {
		return concrete == null;
	}

	public WorkingCalendar intersectWith(WorkingCalendar other) throws InvalidCalendarIntersectionException {
		CalendarDefinition newDef = new CalendarDefinition();

		// do week
    	WorkWeek weekResult = new WorkWeek();
        for (int i = 0; i < WorkWeek.DAYS_IN_WEEK; i++)
        	weekResult.workDay[i] = getDerivedWeekDay(i).intersectWith(other.getDerivedWeekDay(i));
        weekResult.updateWorkingDuration();

        if (weekResult.getDuration() == 0) // a calendar cannot have no working time for its work week
        	throw new InvalidCalendarIntersectionException();

        // do exceptions
		CalendarDefinition thisDef = getConcreteInstance();
		CalendarDefinition otherDef = other.getConcreteInstance();
		WorkDay exceptionDay;
		// merge exceptions
		for (int i = 0; i < thisDef.exceptions.length; i++) {
			exceptionDay = thisDef.exceptions[i];
			CalendarDefinition.addIntersectedException(newDef.dayExceptions, exceptionDay, otherDef);
		}
		for (int i = 0; i < otherDef.exceptions.length; i++) {
			exceptionDay = otherDef.exceptions[i];
			CalendarDefinition.addIntersectedException(newDef.dayExceptions, exceptionDay, thisDef);
		}
		CalendarDefinition.addIntersectedWorkWeekPeriods(newDef, thisDef, otherDef);
		newDef.addSentinelsAndMakeArray();
        newDef.week = weekResult;

        WorkingCalendar intersection = new WorkingCalendar();
        intersection.concrete = newDef;
        intersection.setName("AssignCal: " + getName() + "/" + other.getName());
        return intersection;

    }
	public void addCalendarTime(long start, long end) {
		addCalendarTime(start, end, CalendarOption.getInstance().isAddedCalendarTimeIsNonStop());
	}

	public void addCalendarTime(long start, long end, boolean nonStop) {
		start = DateTime.dayFloor(start);
		end = DateTime.dayFloor(end);

		for (long day = start; day < end; day = DateTime.nextDay(day)) {
			WorkDay workDay = new WorkDay(day,day);
			WorkingHours hours = nonStop
					 ? WorkingHours.getNonStop().clone()
					 : WorkingHours.getDefault().clone();

			workDay.setWorkingHours(hours);
			addOrReplaceException(workDay);
		}
		invalidate(); // the calendar needs to be reevaluated
	}

	private transient boolean dirty;
	public boolean isDirty() {
		return dirty;
	}
	public void setDirty(boolean dirty) {
		this.dirty = dirty;
	}

	public void removeEmptyDays() {
		int nullCount=0;
		for (int i = 0; i < 7; i++) {
			WorkDay w = getWeekDay(i);
			if (w == null)
				continue;
			if (w.getWorkingHours() == null || !w.getWorkingHours().hasHours())
				setWeekDay(i,null);
			if (getWeekDay(i) == null)
				nullCount++;
		}

	}

	private static IllegalStateException impossibleCircularDependency(CircularDependencyException e) {
		return new IllegalStateException("Unexpected circular calendar dependency during instance creation", e);
	}

}
