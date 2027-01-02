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
package com.microproject.exchange.serialize;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.mpxj.AccrueType;
import org.mpxj.ConstraintType;
import org.mpxj.LocalTimeRange;
import java.time.DayOfWeek;
import org.mpxj.DayType;
import org.mpxj.EarnedValueMethod;
import org.mpxj.FieldContainer;
import org.mpxj.MPXJException;
import org.mpxj.Priority;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectCalendarException;
import org.mpxj.ProjectCalendarHours;
import org.mpxj.ProjectCalendarWeek;
import org.mpxj.ProjectProperties;
import org.mpxj.RecurringData;
import org.mpxj.Resource;
import org.mpxj.ResourceField;
import org.mpxj.ResourceAssignment;
import org.mpxj.ScheduleFrom;
import org.mpxj.Task;
import org.mpxj.TaskMode;
import org.mpxj.TaskType;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;
import org.mpxj.WorkContour;

import com.microproject.exchange.normalize.ExternalDuration;
import com.microproject.exchange.ImportedCalendarService;
import com.microproject.exchange.mpxj.MpxjApi;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.Rate;
import com.microproject.interval.ValueObjectForInterval;
import com.microproject.field.CustomFields;
import com.microproject.node.VoidNodeImpl;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.costing.CostRate;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkRange;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.calendar.WorkWeekPeriod;
import com.microproject.model.calendar.RecurringCalendarException;
import com.microproject.exchange.mpx.converter.MpxCalendarRecurrenceConverter;
import com.microproject.core.time.TimeUtil;
import com.microproject.exchange.mpx.converter.MpxCalendarDateConverter;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.exchange.mpx.converter.MpxResourceAvailabilityConverter;
import com.microproject.exchange.mpx.converter.MpxUtils;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.util.DateTime;
import com.microproject.util.MathUtils;
import com.microproject.exchange.serialize.linker.ResourceLinker;
/**
 *
 */
public class MPXConverter {
	private static final Logger logger = Logger.getLogger(MPXConverter.class.getName());

	public static int nameFieldWidth = Configuration.getFieldFromId("Field.name").getTextWidth();
	// IDs and calendar mappings belong to the same export operation. Nested exports
	// restore the caller's frame; the outermost finally removes the thread-local.
	private record ExportContext(ExportIdAllocator ids, ImportedCalendarService calendars,
	                             ExportContext parent) {}
	private static final ThreadLocal<ExportContext> EXPORT_CONTEXT = new ThreadLocal<>();

	public static void beginExport(com.microproject.model.task.Project project) {
		ExportIdAllocator allocator = new ExportIdAllocator();
		allocator.resources.reserve(ResourceLinker.resourcesInExportOrder(project));
		// Reserve persisted UIDs before assigning IDs to new, negative-ID tasks.
		for (com.microproject.model.task.Task task : project.getTaskList()) {
			if (task.getUniqueId() > 0 && task.getUniqueId() <= Integer.MAX_VALUE) {
				allocator.get(IdNamespace.TASK, task.getUniqueId());
			}
		}
		ExportContext previous = EXPORT_CONTEXT.get();
		// The fallback IDs of direct standalone converter calls have no active
		// export and must not become a parent of a real serialization.
		ExportContext parent = previous != null && previous.calendars() != null ? previous : null;
		EXPORT_CONTEXT.set(new ExportContext(allocator, new ImportedCalendarService(), parent));
	}

	static void registerExportedCalendar(ProjectCalendar converted, WorkingCalendar source) {
		ExportContext context = EXPORT_CONTEXT.get();
		if (context == null || context.calendars() == null) throw new IllegalStateException("No active export");
		context.calendars().addExportedCalendar(converted, source);
	}

	static ProjectCalendar findExportedCalendar(WorkCalendar source) {
		ExportContext context = EXPORT_CONTEXT.get();
		return context == null || context.calendars() == null ? null : context.calendars().findExportedCalendar(source);
	}

	public static void endExport() {
		ExportContext context = EXPORT_CONTEXT.get();
		if (context == null || context.parent() == null) EXPORT_CONTEXT.remove();
		else EXPORT_CONTEXT.set(context.parent());
	}

	private static int exportId(IdNamespace namespace, long sourceId) {
		ExportContext context = EXPORT_CONTEXT.get();
		if (context == null) {
			context = new ExportContext(new ExportIdAllocator(), null, null);
			EXPORT_CONTEXT.set(context);
		}
		return context.ids().get(namespace, sourceId);
	}

	/** Returns the exact MSPDI UID assigned to a resource during the active export. */
	public static int exportedResourceUniqueId(ResourceImpl resource) {
		if (resource.isDefault()) return com.microproject.model.resource.EnterpriseResource.UNASSIGNED_ID;
		ExportContext context = EXPORT_CONTEXT.get();
		if (context != null && context.calendars() != null)
			return context.ids().resources.uniqueId(resource);
		// Direct converter callers have no document projection. Keep their numeric
		// fallback; retaining live Resource objects in that ThreadLocal would leak.
		long uid = resource.getExternalId();
		if (uid <= 0L) uid = resource.getUniqueId();
		if (uid <= 0L) uid = resource.getId();
		return exportId(IdNamespace.RESOURCE, uid);
	}

	private static int exportedResourceRowId(ResourceImpl resource) {
		ExportContext context = EXPORT_CONTEXT.get();
		return context != null && context.calendars() != null
			? context.ids().resources.rowId(resource)
			: exportId(IdNamespace.RESOURCE_ROW, resource.getId());
	}

	/** Returns the MSPDI resource identities in the exact order used by ResourceLinker. */
	public static Map<Long, Long> exportedResourceIdentities(Project project) throws IOException {
		beginExport(project);
		try {
			Map<Long, Long> identities = new java.util.LinkedHashMap<>();
			java.util.Set<Long> serializedIds = new java.util.HashSet<>();
			for (ResourceImpl resource : ResourceLinker.resourcesInExportOrder(project)) {
				if (resource.isDefault()) continue;
				Long sourceId = Long.valueOf(resource.getUniqueId());
				long serializedId = exportedResourceUniqueId(resource);
				if (identities.containsKey(sourceId) || !serializedIds.add(Long.valueOf(serializedId)))
					throw new IOException("Duplicate resource identity during MSPDI export");
				identities.put(sourceId, Long.valueOf(serializedId));
			}
			return java.util.Collections.unmodifiableMap(identities);
		} finally {
			endExport();
		}
	}


	public static void toMPXOptions(Project project, ProjectProperties projectHeader) {

		CalendarOption calendarOption = project.getCalendarOption();
		if (calendarOption == null) calendarOption = CalendarOption.getDefaultInstance();
		com.microproject.datatype.DurationDefaults defaults = project.getDurationDefaults();
		projectHeader.setMinutesPerDay(Integer.valueOf(mspdiInteger(defaults.minutesPerDay(), "MinutesPerDay")));
		projectHeader.setMinutesPerWeek(Integer.valueOf(mspdiInteger(defaults.minutesPerWeek(), "MinutesPerWeek")));
		projectHeader.setDaysPerMonth(Integer.valueOf(mspdiInteger(defaults.daysPerMonth(), "DaysPerMonth")));
		projectHeader.setDefaultDurationUnits(MpxUtils.toMpxTimeUnit(defaults.durationEnteredIn()));
		projectHeader.setDefaultWorkUnits(MpxUtils.toMpxTimeUnit(defaults.workUnit()));

		setDefaultTimes(projectHeader, project, calendarOption);
		setCalendarStarts(projectHeader, project.getCalendarOption());
	}

	/** The document's own week start and fiscal year start, not those of whichever document is current. */
	private static void setCalendarStarts(ProjectProperties projectHeader, CalendarOption option) {
		if (option == null) return;
		// java.util.Calendar counts from Sunday = 1, java.time from Monday = 1.
		projectHeader.setWeekStartDay(java.time.DayOfWeek.of((option.getWeekStartsOn() + 5) % 7 + 1));
		// The option keeps 0 for an untouched January.
		projectHeader.setFiscalYearStartMonth(Integer.valueOf(Math.max(1, option.getFiscalYearStartsIn())));
	}

	private static int mspdiInteger(double value, String name) {
		if (!Double.isFinite(value) || value < 1.0D || value > Integer.MAX_VALUE || value != Math.rint(value))
			throw new IllegalArgumentException("Project " + name + " must be a positive whole number for MSPDI export");
		return (int) value;
	}

	public static void toMPXProject(Project project,ProjectProperties projectHeader) {
		toMPXProject(project, projectHeader, false);
	}

	static void toMPXProject(Project project, ProjectProperties projectHeader, boolean nativeMpoSnapshot) {
		projectHeader.setName(project.getName());
		projectHeader.setProjectTitle(project.getName());
		projectHeader.setComments(project.getNotes());
		projectHeader.setManager(project.getManager());
		projectHeader.setComments(removeInvalidChars(project.getNotes()));
		// MSPDI requires this flag to state which boundary is used to schedule
		// the project.  Writing both dates without it causes readers to assume a
		// forward schedule and loses a finish-scheduled project's semantics.
		projectHeader.setScheduleFrom(project.isForward() ? ScheduleFrom.START : ScheduleFrom.FINISH);
		projectHeader.setNewTasksAreManual(project.isNewTasksManual());
		projectHeader.setEditableActualCosts(project.isManualActualCostMode());
		projectHeader.setStartDate(toMpxDate(project.getStartDate()));
		// In a native forward schedule the finish is a derived wall time, not an instant.
		// Applying the host's offset can shift it on a DST Sunday, including on recovery.
		Long input = project.getNativeScheduleInput();
		// Never mix encodings if the existing start projection itself shifted: such
		// a header cannot establish a native declaration, and could become inverted.
		boolean nativeForward = nativeMpoSnapshot && project.isForward() && input != null && input == project.getStartDate()
			&& input.equals(MpxDates.toModelWallTime(projectHeader.getStartDate()));
		// Backward files must reopen with the stable scheduler input, not a roll-up of
		// constrained tasks. Standard XML gets it in MSPDISerializer; MPP keeps its header.
		if (nativeMpoSnapshot && !project.isForward()) {
			writeEnteredFinish(project, projectHeader);
		} else {
			projectHeader.setFinishDate(nativeForward ? MpxDates.fromModelWallTime(project.getEnd()) : toMpxDate(project.getEnd()));
		}
		// MSPDI StatusDate is optional: omit it for NA so Microsoft Project keeps
		// using the current date.
		projectHeader.setStatusDate(project.isStatusDateSet() ? MpxDates.fromModelWallTime(project.getStatusDate()) : null);
	}


	/** A project scheduled from its finish is planned from the entered date, not from the calculated end (#3523). */
	static void writeEnteredFinish(Project project, ProjectProperties projectHeader) {
		long finishInput = project.getFinishDate();
		projectHeader.setFinishDate(finishInput == 0L ? null : MpxDates.fromModelWallTime(finishInput));
	}

	public static void toMpxCalendar(WorkingCalendar workCalendar,ProjectCalendar mpx) {
		mpx.setName(workCalendar.getName());
		mpx.setUniqueID(Integer.valueOf(exportId(IdNamespace.CALENDAR, workCalendar.getUniqueId())));

		for (int i = 0; i < 7; i++) {// MPX days go from SUNDAY=1 to SATURDAY=7
			WorkDay day= workCalendar.getDerivedWeekDay(i);
			ProjectCalendarHours mpxDay = null;
			DayOfWeek d = com.microproject.exchange.mpx.converter.MpxDates.toDayOfWeek(i+1);
			if (day == null) {
				mpx.setCalendarDayType(d,DayType.DEFAULT); // claur
			} else {
				mpx.setWorkingDay(d,day.isWorking());
				if (day.isWorking()) {
					mpxDay = mpx.addCalendarHours(d);
					toMpxCalendarDay(day,mpxDay);
				}
			}
		}
		for (WorkWeekPeriod period : workCalendar.getEffectiveWorkWeekPeriods()) {
			ProjectCalendarWeek mpxWeek = mpx.addWorkWeek();
			mpxWeek.setName(period.getName());
			mpxWeek.setDateRange(new org.mpxj.LocalDateRange(
				com.microproject.exchange.mpx.converter.MpxDates.toLocalDate(MpxCalendarDateConverter.toMpxDate(period.getStart())),
				com.microproject.exchange.mpx.converter.MpxDates.toLocalDate(MpxCalendarDateConverter.toMpxDate(period.getEnd()))));
			for (int i = 0; i < 7; i++) {
				DayOfWeek mpxDay = com.microproject.exchange.mpx.converter.MpxDates.toDayOfWeek(i + 1);
				WorkDay workDay = period.getWeekDay(i);
				if (workDay == null) {
					mpxWeek.setCalendarDayType(mpxDay, DayType.DEFAULT);
				} else if (!workDay.isWorking()) {
					mpxWeek.setCalendarDayType(mpxDay, DayType.NON_WORKING);
				} else {
					mpxWeek.setCalendarDayType(mpxDay, DayType.WORKING);
					ProjectCalendarHours mpxHours = mpxWeek.addCalendarHours(mpxDay);
					toMpxCalendarDay(workDay, mpxHours);
				}
			}
		}

		MpxCalendarRecurrenceConverter recurrenceConverter = new MpxCalendarRecurrenceConverter();
		for (RecurringCalendarException recurring : workCalendar.getEffectiveRecurringExceptions()) {
			WorkDay template = recurring.getTemplate();
			RecurringData recurrence = recurrenceConverter.to(recurring.getRecurrence());
			ProjectCalendarException exception = mpx.addCalendarException(recurrence);
			if (template.getDescription() != null) exception.setName(template.getDescription());
			toMpxExceptionDay(template, exception);
		}

		// Calendar export is flat. Include inherited explicit dates, with child overrides,
		// but not occurrences generated by the recurrence rules already written above.
		WorkDay[] workDays = workCalendar.getConcreteInstance().getExceptionDays();
		if (workDays!=null)
			for (int i=0;i<workDays.length;i++){
				if (workDays[i]==null||workDays[i].getStart()==0L||workDays[i].getStart()==Long.MAX_VALUE)
					continue;
				java.time.LocalDate start = com.microproject.exchange.mpx.converter.MpxDates.toLocalDate(MpxCalendarDateConverter.toMpxDate(workDays[i].getStart()));
				// Keep both bounds as calendar dates; MPXJ treats the exception end
				// date as inclusive and normalizes its time component.
				java.time.LocalDate end = com.microproject.exchange.mpx.converter.MpxDates.toLocalDate(MpxCalendarDateConverter.toMpxDate(workDays[i].getEnd()));
				ProjectCalendarException exception=mpx.addCalendarException(start,end); //claur
				if (workDays[i].getDescription() != null)
					exception.setName(workDays[i].getDescription());
				
				toMpxExceptionDay(workDays[i],exception);
			}
		// Write effective working time into each calendar instead of creating
		// MPXJ parent links. This preserves calendar behavior and prevents a
		// malformed source hierarchy from forming a recursive derived-calendar graph.
	}

	public static  void toMpxCalendarDay(WorkDay day,ProjectCalendarHours mpxDay) {
		addRanges(day, mpxDay);
	}

	/** ProjectCalendarException is a ProjectCalendarHours, so the range copy is shared. */
	public static  void toMpxExceptionDay(WorkDay day,ProjectCalendarException mpxDay) {
		addRanges(day, mpxDay);
	}

	private static void addRanges(WorkDay day, ProjectCalendarHours mpxDay) {
		if  (day==null)
			return;
		for (WorkRange range : day.getWorkingHours().getIntervals()) {
			if (range!=null)
				mpxDay.add(new LocalTimeRange(toMpxDate(range.getNormalizedStartTime().getTime()).toLocalTime(),
						toMpxDate(range.getNormalizedEndTime().getTime()).toLocalTime()));
		}
	}


	public static void toMPXResource(ResourceImpl sourceResource,Resource mpxResource) {
		toMPXResource(null, sourceResource, mpxResource);
	}

	public static void toMPXResource(Project project, ResourceImpl sourceResource, Resource mpxResource) {
		toMPXResource(project, sourceResource, mpxResource, null);
	}

	static void toMPXResource(Project project, ResourceImpl sourceResource, Resource mpxResource,
			org.mpxj.ProjectFile nativeMpo) {
		DurationDefaults defaults = project == null ? DurationDefaults.PRODUCT_DEFAULTS : project.getDurationDefaults();
		boolean material = nativeMpo != null && sourceResource.getResourceTypeKind()
			== com.microproject.model.resource.ResourceType.Kind.MATERIAL;
		if (material) {
			mpxResource.setType(org.mpxj.ResourceType.MATERIAL);
			String label = sourceResource.getMaterialLabel();
			if (label != null && !label.isEmpty())
				mpxResource.setUnitOfMeasure(nativeMpo.getUnitsOfMeasure().getOrCreateByAbbreviation(label));
		}
		// MSPDI marks a cost resource with IsCostResource.
		if (sourceResource.getResourceTypeKind() == com.microproject.model.resource.ResourceType.Kind.COST)
			mpxResource.setType(org.mpxj.ResourceType.COST);
		// Validate and install the full interval table before writing any other target fields.
		MpxResourceAvailabilityConverter.to(sourceResource.getAvailabilityTable(), mpxResource);
		mpxResource.setName(removeInvalidChars(sourceResource.getName()));
		mpxResource.setNotes(removeInvalidChars(sourceResource.getNotes()));
		mpxResource.setAccrueAt(AccrueType.getInstance(sourceResource.getAccrueAt()));
		for (int tableIndex = 0; tableIndex < org.mpxj.CostRateTable.MAX_TABLES; tableIndex++) {
			com.microproject.model.costing.CostRateTable sourceTable = sourceResource.getCostRateTableIfPresent(tableIndex);
			org.mpxj.CostRateTable targetTable = new org.mpxj.CostRateTable();
			if (sourceTable != null) {
				for (ValueObjectForInterval value : sourceTable.getList()) {
					CostRate rate = (CostRate) value;
					boolean openEnd = value.getEnd() >= com.microproject.util.DateTime.getMaxDate().getTime();
					java.time.LocalDateTime start = value.isFirst() ? org.mpxj.common.LocalDateTimeHelper.START_DATE_NA
						: material ? MpxDates.fromModelWallTime(value.getStart()) : MpxDates.toLocalDateTime(new Date(value.getStart()));
					java.time.LocalDateTime end = openEnd ? org.mpxj.common.LocalDateTimeHelper.END_DATE_NA
						: material ? MpxDates.fromModelWallTime(value.getEnd()) : MpxDates.toLocalDateTime(new Date(value.getEnd()));
					if (material && !Double.isFinite(rate.getCostPerUse()))
						throw new IllegalArgumentException("MPO cannot preserve this material cost per use");
					if (material && (start.getNano() != 0 || end.getNano() != 0
							|| !value.isFirst() && start.equals(org.mpxj.common.LocalDateTimeHelper.START_DATE_NA)
							|| !openEnd && end.equals(org.mpxj.common.LocalDateTimeHelper.END_DATE_NA)))
						throw new IllegalArgumentException("MPO cannot preserve this material rate effective date");
					targetTable.add(new org.mpxj.CostRateTableEntry(start, end,
						Double.valueOf(rate.getCostPerUse()),
						material ? toMpxMaterialRate(rate.getStandardRate(), false) : toMPXRate(rate.getStandardRate(), defaults),
						material ? toMpxMaterialRate(rate.getOvertimeRate(), true) : toMPXRate(rate.getOvertimeRate(), defaults)));
				}
			}
			// MPXJ and the domain both number tables A-E as 0-4.
			mpxResource.setCostRateTable(tableIndex, targetTable);
		}
		mpxResource.setGroup(sourceResource.getGroup());
		mpxResource.setEmailAddress(sourceResource.getEmailAddress());
		mpxResource.setGeneric(sourceResource.isGeneric()); // fix for 2024492

		mpxResource.setInitials(sourceResource.getInitials());
		int resourceId = sourceResource.isDefault() ? 0
			: exportedResourceRowId(sourceResource);
		mpxResource.setID(resourceId);
		// The unassigned singleton is a sentinel, not a new resource requiring an ID.
		mpxResource.setUniqueID(exportedResourceUniqueId(sourceResource));
		// MPXJ 16 derives MaxUnits from the availability table written above.

		WorkingCalendar sourceCalendar = (WorkingCalendar)sourceResource.getWorkCalendar();
		if (sourceCalendar != null) { // there should be a calendar, except for the unassigned instance
			ProjectCalendar mpxCalendar = findExportedCalendar(sourceCalendar);
			if (mpxCalendar == null) {
				try {
					mpxCalendar = mpxResource.addCalendar();
				} catch (MPXJException e) {
					logger.log(Level.WARNING, "Failed to add resource calendar", e);
					return;
				}
				toMpxCalendar(sourceCalendar,mpxCalendar);
			}
			mpxResource.setCalendar(mpxCalendar);
		}
		toMpxCustomFields(sourceResource.getCustomFields(),mpxResource, CustomFieldsMapper.getInstance().resourceMaps, defaults);


	}


	public static void toMpxCustomFields(CustomFields sourceFields,FieldContainer mpx, CustomFieldsMapper.Maps maps) {
		toMpxCustomFields(sourceFields, mpx, maps, DurationDefaults.PRODUCT_DEFAULTS);
	}

	private static void toMpxCustomFields(CustomFields sourceFields, FieldContainer mpx,
		CustomFieldsMapper.Maps maps, DurationDefaults defaults) {
		for (int i = 0; i < maps.costMap.length; i++) {
			double cost = sourceFields.getCustomCost(i);
			if (cost != 0.0D)
				mpx.set(maps.costMap[i],Double.valueOf(cost));
		}
		// Custom date, finish and start store floating model times, not instants in the host zone.
		for (int i = 0; i < maps.dateMap.length; i++) {
			long d = sourceFields.getCustomDate(i);
			if (d != 0)
				mpx.set(maps.dateMap[i], MpxDates.fromModelWallTime(d));
		}
		for (int i = 0; i < maps.durationMap.length; i++) {
			long d = sourceFields.getCustomDuration(i);
			if (Duration.millis(d) != 0)
				mpx.set(maps.durationMap[i],toMPXDuration(d, defaults));
		}
		for (int i = 0; i < maps.finishMap.length; i++) {
			long d = sourceFields.getCustomFinish(i);
			if (d != 0)
				mpx.set(maps.finishMap[i], MpxDates.fromModelWallTime(d));
		}
		for (int i = 0; i < maps.flagMap.length; i++) {
			boolean b = sourceFields.getCustomFlag(i);
			if (b)
				mpx.set(maps.flagMap[i],Boolean.TRUE);
		}
		for (int i = 0; i < maps.numberMap.length; i++) {
			double n = sourceFields.getCustomNumber(i);
			if (n != 0.0D)
				mpx.set(maps.numberMap[i],Double.valueOf(n));
		}
		for (int i = 0; i < maps.startMap.length; i++) {
			long d = sourceFields.getCustomStart(i);
			if (d != 0)
				mpx.set(maps.startMap[i], MpxDates.fromModelWallTime(d));
		}
		for (int i = 0; i < maps.textMap.length; i++) {
			String s = sourceFields.getCustomText(i);
			if (s != null) {
				mpx.set(maps.textMap[i],MPXConverter.removeInvalidChars(s));
			}
		}
	}

	public static void toMPXAssignment(Assignment assignment, ResourceAssignment mpxAssignment) {
		toMPXAssignment(assignment, mpxAssignment, false);
	}

	static void toMPXAssignment(Assignment assignment, ResourceAssignment mpxAssignment, boolean nativeMpo) {
		var aggregate = assignment.getImportedAggregateWork();
		if (aggregate != null) {
			if (!nativeMpo) throw new IllegalStateException("Cannot export unknown work distribution");
			DurationDefaults defaults = assignment.getTask().getProject().getDurationDefaults();
			if (assignment.getStart() != 0L) mpxAssignment.setStart(toMpxDate(assignment.getStart()));
			if (assignment.getEnd() != 0L) mpxAssignment.setFinish(toMpxDate(assignment.getEnd()));
			mpxAssignment.setNotes(assignment.getNotes());
			mpxAssignment.setUnits(MathUtils.roundToDecentPrecision(assignment.getUnits() * 100D));
			if (aggregate.actualStart() != null) mpxAssignment.setActualStart(com.microproject.exchange.mpx.converter.MpxDates.fromModelWallTime(aggregate.actualStart()));
			if (aggregate.actualFinish() != null) mpxAssignment.setActualFinish(com.microproject.exchange.mpx.converter.MpxDates.fromModelWallTime(aggregate.actualFinish()));
			if (aggregate.work() != null) mpxAssignment.setWork(toMPXDuration(aggregate.work(), defaults));
			if (aggregate.actualWork() != null) mpxAssignment.setActualWork(toMPXDuration(aggregate.actualWork(), defaults));
			if (aggregate.remainingWork() != null) mpxAssignment.setRemainingWork(toMPXDuration(aggregate.remainingWork(), defaults));
			mpxAssignment.setWorkContour(MpxjApi.workContour(8));
			return;
		}
		boolean material = nativeMpo && assignment.getResource().getResourceTypeKind()
			== com.microproject.model.resource.ResourceType.Kind.MATERIAL;
		if (material) {
			toMpxFixedMaterial(assignment, mpxAssignment);
			return;
		}
		mpxAssignment.setNotes(assignment.getNotes());
//		long work = assignment.isDefault() ? 0 : assignment.getWork(null); // microsoft considers no work on default assignments
		long work = assignment.getWork(null); // microsoft considers no work on default assignments
		if (assignment.getStart() != 0L)
			mpxAssignment.setStart(toMpxDate(assignment.getStart()));
		// A native file keeps the gaps of a split with the task only, as it always has; other formats need the dates.
		java.util.function.LongUnaryOperator date = nativeMpo ? assignment::dateWithoutSplitGaps
			: java.util.function.LongUnaryOperator.identity();
		if (assignment.getEnd() != 0L)
			mpxAssignment.setFinish(toMpxDate(date.applyAsLong(assignment.getEnd())));
		DurationDefaults defaults = assignment.getTask() == null || assignment.getTask().getProject() == null
			? DurationDefaults.PRODUCT_DEFAULTS : assignment.getTask().getProject().getDurationDefaults();
		// The work of a cost resource carries the "no time unit" mark, which MSPDI has no format for.
		mpxAssignment.setWork(MPXConverter.toMPXDuration(Duration.millis(work), defaults));
		mpxAssignment.setActualWork(MPXConverter.toMPXDuration(Duration.millis(assignment.getActualWork(null)), defaults));
		long assignmentWork = Duration.millis(assignment.getWork(null));
		double percentWorkComplete = assignmentWork == 0L ? 0.0d
				: ((double) Duration.millis(assignment.getActualWork(null))) / assignmentWork;
		mpxAssignment.setPercentageWorkComplete(percentWorkComplete * 100.0d);
		if (assignment.getActualStart() != 0L)
			mpxAssignment.setActualStart(toMpxDate(assignment.getActualStart()));
		if (assignment.getResource().getResourceTypeKind() == com.microproject.model.resource.ResourceType.Kind.COST
				&& assignment.getActualStart() != 0L && assignment.getStop() != 0L)
			mpxAssignment.setStop(toMpxDate(date.applyAsLong(assignment.getStop())));
		if (assignment.getActualFinish() != 0L)
			mpxAssignment.setActualFinish(toMpxDate(date.applyAsLong(assignment.getActualFinish())));
    	mpxAssignment.setUnits(MathUtils.roundToDecentPrecision(assignment.getUnits()*100.0D));
		mpxAssignment.setRemainingWork(MPXConverter.toMPXDuration(Duration.millis(assignment.getRemainingWork()), defaults)); //2007
		if (assignment.hasOvertimeWork())
			writeOvertime(assignment, mpxAssignment, defaults);
    	long delay = Duration.millis(assignment.getDelay());
    	if (delay != 0) {
			mpxAssignment.setDelay(MPXConverter.toMPXDuration(assignment.getDelay(), defaults));
    	}

		long levelingDelay = Duration.millis(assignment.getLevelingDelay());
		if (levelingDelay != 0) {
			mpxAssignment.setLevelingDelay(MPXConverter.toMPXLevelingDelay(assignment.getLevelingDelay()));
		}


		// Absent means table A, as before.
		if (assignment.getCostRateIndex() != 0)
			mpxAssignment.setCostRateTableIndex(assignment.getCostRateIndex());

		// Only dated rows state the days that actual work added to the calendar of the assignment (#4046).
		boolean dated = exportsDatedWork(assignment);
		mpxAssignment.setWorkContour(MpxjApi.workContour(dated ? ContourTypes.Kind.CONTOURED.code()
			: assignment.getWorkContourType()));
		if (dated)
			toMPXTimephasedWork(assignment, mpxAssignment, nativeMpo);
		writeAssignmentBaselines(assignment, mpxAssignment, defaults);


	}

	/** Dated work rows and their output normalization share this exact ownership contract. */
	static boolean exportsDatedWork(Assignment assignment) {
		return assignment.getWorkContour().isPersonal()
			|| assignment.isLabor() && assignment.hasActualWorkCalendar()
				&& Duration.millis(assignment.getWork(null)) > 0L;
	}

	/** Work above includes the overtime; without these elements a reader takes all of it as regular work (#3360). */
	private static void writeOvertime(Assignment assignment, ResourceAssignment mpxAssignment, DurationDefaults defaults) {
		long overtime = assignment.getDetail().getOvertimeWork();
		long actual = assignment.getActualOvertimeWork();
		mpxAssignment.setOvertimeWork(toMPXDuration(overtime, defaults));
		mpxAssignment.setActualOvertimeWork(toMPXDuration(actual, defaults));
		mpxAssignment.setRemainingOvertimeWork(toMPXDuration(overtime - actual, defaults));
		mpxAssignment.setOvertimeCost(assignment.getOvertimeCost());
		mpxAssignment.setActualOvertimeCost(assignment.getActualOvertimeCost());
		mpxAssignment.setRemainingOvertimeCost(assignment.getRemainingOvertimeCost());
	}

	private static void writeAssignmentBaselines(Assignment assignment, ResourceAssignment mpxAssignment,
			DurationDefaults defaults) {
		for (int snapshotId = 0; snapshotId <= 10; snapshotId++) {
			Assignment.BaselineValues baseline = assignment.getBaselineValues(snapshotId);
			Assignment baselineAssignment = assignment.getBaselineAssignment(Integer.valueOf(snapshotId), false);
			if (baseline == null && baselineAssignment == null)
				continue;
			java.time.LocalDateTime baselineStart = baseline == null ? null
				: MpxDates.fromModelWallTime(baseline.start());
			java.time.LocalDateTime baselineFinish = baseline == null ? null
				: MpxDates.fromModelWallTime(baseline.finish());
			org.mpxj.Duration baselineWork = baseline == null || baseline.work() == null
				? null : toMPXDuration(Duration.millis(baseline.work().longValue()), defaults);
			if (snapshotId == 0) {
				mpxAssignment.setBaselineStart(baselineStart);
				mpxAssignment.setBaselineFinish(baselineFinish);
				mpxAssignment.setBaselineWork(baselineWork);
			} else {
				mpxAssignment.setBaselineStart(snapshotId, baselineStart);
				mpxAssignment.setBaselineFinish(snapshotId, baselineFinish);
				mpxAssignment.setBaselineWork(snapshotId, baselineWork);
			}
		}
	}

	/**
	 * Whether a material assignment consumes per time ("5/d").  A percentage is left over from a work resource
	 * that became material; it means nothing here, and the number itself is the quantity.
	 */
	private static boolean isConsumptionPerTime(Assignment source) {
		return source.isTemporal() && source.getRate().getTimeUnit() != com.microproject.datatype.TimeUnit.PERCENT;
	}

	/** The MSPDI units of a material assignment: its quantity, or the quantity per unit of time. */
	static double materialUnits(Assignment source) {
		return isConsumptionPerTime(source)
			? source.getUnits() * Duration.timeUnitFactor(source.getRate().getTimeUnit(), source.getProject().getDurationDefaults())
			: source.getUnits();
	}

	private static void toMpxFixedMaterial(Assignment source, ResourceAssignment target) {
		boolean perTime = isConsumptionPerTime(source);
		int per = source.getRate().getTimeUnit();
		double quantity = materialUnits(source);
		double total = perTime ? source.getUnits() * source.getDurationMillis() : quantity;
		if (!Double.isFinite(quantity * 100D) || !Double.isFinite(total) || quantity < 0D
				|| source.hasOvertimeWork() || source.getCostContour().isPersonal()
				|| source.hasImportedTimephasedWork())
			throw new IllegalArgumentException("MPO cannot preserve this material assignment's quantity or schedule");
		if (!Assignment.canRepresentFixedMaterialDates(source.getStart(), source.getEnd(), source.getActualStart(),
				source.getActualFinish(), source.getActualStart() == 0L ? 0L : source.getStop()))
			throw new IllegalArgumentException("MPO cannot preserve these material assignment dates");
		writeAssignmentBaselines(source, target, source.getProject().getDurationDefaults());
		target.setNotes(source.getNotes());
		target.setStart(MpxDates.fromModelWallTime(source.getStart()));
		target.setFinish(MpxDates.fromModelWallTime(source.getEnd()));
		target.setUnits(quantity * 100D);
		target.setVariableRateUnits(perTime ? MpxUtils.toMpxTimeUnit(per) : null);
		// A personal contour of a material assignment is in assignment-exact-values.json.
		target.setWorkContour(MpxjApi.workContour(source.getWorkContour().isPersonal()
			? ContourTypes.Kind.FLAT.code() : source.getWorkContourType()));
		long levelingDelay = Duration.millis(source.getLevelingDelay());
		if (levelingDelay != 0L)
			target.setLevelingDelay(MPXConverter.toMPXLevelingDelay(source.getLevelingDelay()));
		// MPXJ represents MSPDI material Work quantities as ISO durations in hours, not scheduling time.
		target.setWork(org.mpxj.Duration.getInstance(total, TimeUnit.HOURS));
		target.setRemainingWork(org.mpxj.Duration.getInstance(total, TimeUnit.HOURS));
		target.setPercentageWorkComplete(0D);
		if (source.getActualStart() != 0L) {
			target.setActualStart(MpxDates.fromModelWallTime(source.getActualStart()));
			if (source.getStop() != 0L)
				target.setStop(MpxDates.fromModelWallTime(source.getStop()));
			if (source.getActualFinish() != 0L)
				target.setActualFinish(MpxDates.fromModelWallTime(source.getActualFinish()));
			target.setActualCost(source.getActualCost(null));
		}
		target.setCostRateTableIndex(source.getCostRateIndex());
		target.setCost(source.getCost(null));
		long delay = Duration.millis(source.getDelay());
		if (delay != 0L)
			target.setDelay(toMPXDuration(delay, source.getProject().getDurationDefaults()));
	}

	static List<TimephasedWork> baselineTimephasedWorkRows(Assignment baseline) {
		List<TimephasedWork> intervals = new ArrayList<>();
		long total = appendProfileTimephasedWork(intervals, baseline.getWorkContour().getContourBuckets(),
			baseline.getStart(), baseline.getDuration(), baseline.getEffectiveWorkCalendar());
		if (total != baseline.getWork(null))
			throw new IllegalArgumentException("Assignment baseline contour does not match its work total");
		return List.copyOf(intervals);
	}

	/** Rows of a native file are profile positions; rows of other formats are on the dates of the work. */
	private static void toMPXTimephasedWork(Assignment assignment, ResourceAssignment mpxAssignment,
			boolean nativeMpo) {
		java.util.function.UnaryOperator<com.microproject.model.assignment.contour.AbstractContourBucket[]> timeline =
			nativeMpo ? java.util.function.UnaryOperator.identity() : assignment::withSplitGaps;
		List<TimephasedWork> actual = new ArrayList<>();
		List<TimephasedWork> remaining = new ArrayList<>();
		if (assignment.hasImportedTimephasedWork()) {
			long actualTotal = appendProfileTimephasedWork(actual,
				timeline.apply(assignment.getContour(Assignment.ACTUAL_WORK)),
				assignment.getStart(), assignment.getDuration(), assignment.getEffectiveWorkCalendar());
			long remainingTotal = appendProfileTimephasedWork(remaining,
				timeline.apply(assignment.getContour(Assignment.REMAINING_WORK)), assignment.getStart(), assignment.getDuration(),
				assignment.getEffectiveWorkCalendar());
			long regular = assignment.regularWork(assignment.getStart(), assignment.getEnd());
			long regularActual = assignment.regularActualWork(assignment.getStart(), assignment.getEnd());
			if (actualTotal != regularActual
					|| remainingTotal != assignment.regularRemainingWork(assignment.getStart(), assignment.getEnd())
					|| Math.addExact(actualTotal, remainingTotal) != regular)
				throw new IllegalArgumentException("Imported timephased profiles do not match assignment totals");
			mpxAssignment.set(org.mpxj.AssignmentField.RAW_TIMEPHASED_ACTUAL_REGULAR_WORK, actual);
			mpxAssignment.set(org.mpxj.AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, remaining);
			return;
		}
		long cursor = calendarStart(assignment.getStart(), assignment.getEffectiveWorkCalendar());
		long stop = nativeMpo ? assignment.dateWithoutSplitGaps(assignment.getStop()) : assignment.getStop();
		long actualTotal = 0L;
		long remainingTotal = 0L;
		long totalBefore = 0L;
		WorkCalendar calendar = assignment.getEffectiveWorkCalendar();
		for (var bucket : timeline.apply(assignment.getWorkContour().getContourBuckets())) {
			long duration = bucket.getBucketDuration(assignment.getDuration());
			long end = calendar.add(cursor, duration, true);
			// The model truncates the running sum of the contour, not each bucket: take each row from the same
			// running total, so that per-bucket truncation cannot lose a millisecond (#3248).
			// Work is read on dates, which a position of a native row is not when the task is split.
			long through = !nativeMpo ? end : calendar.add(assignment.getStart(), assignment.offsetWithSplitGaps(
				calendar.compare(end, assignment.getStart(), false), true), true);
			long cumulativeWork = assignment.regularWork(assignment.getStart(), through);
			long work = cumulativeWork - totalBefore;
			long actualDuration = stop <= cursor ? 0L : Math.min(duration, calendar.compare(Math.min(stop, end), cursor, false));
			long actualWork = actualDuration <= 0L ? 0L
				: assignment.regularActualWork(assignment.getStart(), stop < end ? (nativeMpo ? assignment.getStop() : stop) : through) - actualTotal;
			long remainingWork = work - actualWork;
			if (duration > 0L && end <= cursor)
				throw new IllegalArgumentException("Cannot export a personal contour bucket without a calendar interval");
			if (actualDuration > 0L)
				appendDailyTimephasedWork(actual, cursor, calendar.add(cursor, actualDuration, true), actualWork, calendar);
			if (duration > actualDuration)
				appendDailyTimephasedWork(remaining, calendar.adjustInsideCalendar(calendar.add(cursor, actualDuration, true), false),
					end, remainingWork, calendar);
			totalBefore = cumulativeWork;
			actualTotal = Math.addExact(actualTotal, actualWork);
			remainingTotal = Math.addExact(remainingTotal, remainingWork);
			cursor = calendarStart(end, calendar);
		}
		if (actualTotal != assignment.regularActualWork(assignment.getStart(), assignment.getStop())
				|| Math.addExact(actualTotal, remainingTotal) != assignment.regularWork(assignment.getStart(), assignment.getEnd()))
			throw new IllegalArgumentException("Personal contour does not match assignment work/actual-work totals");
		mpxAssignment.set(org.mpxj.AssignmentField.RAW_TIMEPHASED_ACTUAL_REGULAR_WORK, actual);
		mpxAssignment.set(org.mpxj.AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, remaining);
	}

	private static long appendProfileTimephasedWork(List<TimephasedWork> destination,
		com.microproject.model.assignment.contour.AbstractContourBucket[] buckets, long start, long assignmentDuration,
		WorkCalendar calendar) {
		long cursor = calendarStart(start, calendar);
		long total = 0L;
		for (var bucket : buckets) {
			long duration = bucket.getBucketDuration(assignmentDuration);
			long end = calendar.add(cursor, duration, true);
			long work = Math.round(bucket.getUnits() * duration);
			if (duration > 0L)
				appendDailyTimephasedWork(destination, cursor, end, work, calendar);
			total = Math.addExact(total, work);
			cursor = calendarStart(end, calendar);
		}
		return total;
	}

	private static long calendarStart(long date, WorkCalendar calendar) {
		return calendar.adjustInsideCalendar(date, false);
	}

	static void appendDailyTimephasedWork(List<TimephasedWork> destination, long start, long end, long totalWork,
		WorkCalendar calendar) {
		long cursor = calendarStart(start, calendar);
		long totalDuration = calendar.compare(end, cursor, false);
		if (totalDuration <= 0L) {
			throw new IllegalArgumentException("Cannot export a personal-contour interval without working duration");
		}
		long cumulativeDuration = 0L;
		long previousWork = 0L;
		while (cursor < end) {
			long nextDay = DateTime.nextDay(DateTime.dayFloor(cursor));
			long segmentEnd = Math.min(end, nextDay);
			long workingEnd = segmentEnd == nextDay ? calendar.adjustInsideCalendar(segmentEnd, true) : segmentEnd;
			long duration = calendar.compare(workingEnd, cursor, false);
			if (duration > 0L) {
				cumulativeDuration = Math.addExact(cumulativeDuration, duration);
				long cumulativeWork = cumulativeDuration >= totalDuration ? totalWork
					: Math.round(totalWork * (cumulativeDuration / (double) totalDuration));
				long work = cumulativeWork - previousWork;
				destination.add(timephasedWork(cursor, workingEnd, work));
				previousWork = cumulativeWork;
			}
			if (segmentEnd <= cursor)
				throw new IllegalArgumentException("Cannot advance a personal-contour timephased interval");
			cursor = segmentEnd < end ? calendarStart(segmentEnd, calendar) : segmentEnd;
		}
		if (cumulativeDuration != totalDuration || previousWork != totalWork)
			throw new IllegalArgumentException("Cannot export a personal-contour interval without exact daily work totals");
	}

	private static TimephasedWork timephasedWork(long start, long end, long work) {
		TimephasedWork result = new TimephasedWork();
		result.setStart(toMpxDate(start));
		result.setFinish(toMpxDate(end));
		org.mpxj.Duration amount = org.mpxj.Duration.getInstance(
			work / (double) (60L * 60L * 1000L), TimeUnit.HOURS);
		result.setTotalAmount(amount);
		result.setAmountPerHour(org.mpxj.Duration.getInstance(
			work / (double) (60L * 60L * 1000L) / Math.max(1.0D, (end - start) / (double) (60L * 60L * 1000L)), TimeUnit.HOURS));
		return result;
	}

private static int autoId = 0;



	public static String removeInvalidChars(String in) { // had case of user with newlines in task names
		if (in == null)
			return null;
		StringBuilder inBuf = new StringBuilder(in);
		for (int i = 0; i <inBuf.length(); i++) {
			char c = inBuf.charAt(i);
			if ((c < 0x20 && c != '\r' && c != '\n' && c != '\t') || c == 0xFFFE || c == 0xFFFF) {
				inBuf.setCharAt(i, ' ');
			}
		}
		return inBuf.toString();

	}
	public static  void toMPXTask(NormalTask sourceTask, Task mpxTask) {
		toMPXTask(sourceTask, mpxTask, exportId(IdNamespace.TASK_ROW, sourceTask.getId()),
			exportId(IdNamespace.TASK, sourceTask.getUniqueId()));
	}

	/** Writes a task of another project with free IDs. Its own UID can belong to a task of this project, which
	 * would lose its assignments, and a blank row written later must not get the same one (#3530). */
	static void toMPXExternalTask(NormalTask sourceTask, Task mpxTask, int freeId, int freeUniqueId) {
		toMPXTask(sourceTask, mpxTask, freeId, exportId(IdNamespace.TASK, freeUniqueId));
	}

	private static void toMPXTask(NormalTask sourceTask, Task mpxTask, int taskId, int uniqueId) {
		mpxTask.setName(removeInvalidChars(sourceTask.getName()));
		if (sourceTask.getWbs() != null)
			mpxTask.setWBS(removeInvalidChars(sourceTask.getWbs()));
		mpxTask.setNotes(removeInvalidChars(sourceTask.getNotes()));
		mpxTask.setID(taskId);
		mpxTask.setUniqueID(uniqueId);
		mpxTask.setCreateDate(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(sourceTask.getCreated()));
		DurationDefaults defaults = sourceTask.getProject().getDurationDefaults();
		mpxTask.setDuration(toTaskDuration(sourceTask, defaults)); // set duration without controls
		mpxTask.setWork(toMPXDuration((long) sourceTask.getWork(), defaults));
		mpxTask.setActualWork(toMPXDuration(sourceTask.getActualWork(null), defaults));
		mpxTask.setRemainingWork(toMPXDuration(sourceTask.getRemainingWork(null), defaults));
		// The model stores local wall time encoded in a UTC epoch. MPXJ formats
		// these MSPDI fields in the host zone, so remove that encoding first.
		mpxTask.setStart(toMpxDate(sourceTask.getStart()));
		mpxTask.setFinish(toMpxDate(sourceTask.getEnd()));
		mpxTask.setCritical(Boolean.valueOf(sourceTask.isCritical()));
		mpxTask.setEstimated(sourceTask.isEstimated());
		mpxTask.setEffortDriven(sourceTask.isEffortDriven());
		mpxTask.setType(MpxjApi.taskType(sourceTask.getSchedulingType()));
		mpxTask.setConstraintType(ConstraintType.getInstance(sourceTask.getConstraintType()));
		long constraintDate = sourceTask.getConstraintDate();
		mpxTask.setConstraintDate(constraintDate == 0L ? null : MpxDates.fromModelWallTime(constraintDate));
		mpxTask.setPriority(Priority.getInstance(sourceTask.getPriority()));
		if (sourceTask.getProject().isManualActualCostMode()) {
			mpxTask.setActualCost(sourceTask.getActualCost(null));
			mpxTask.setRemainingCost(sourceTask.getRemainingCost(null));
			mpxTask.setCost(sourceTask.getCost(null));
		}
		mpxTask.setFixedCost(sourceTask.getFixedCost());
		mpxTask.setFixedCostAccrual(AccrueType.getInstance(sourceTask.getFixedCostAccrual()));
		mpxTask.setMilestone(sourceTask.isMarkTaskAsMilestone());
		toMPXTaskTracking(sourceTask, mpxTask);
		// MSPDI stores leveling delay as a count of minutes. Unlike task
		// duration, the scheduling engine keeps this value as an unencoded
		// millisecond offset. Routing it through toMPXDuration() can therefore
		// serialize milliseconds as minutes and create months of artificial delay
		// after an import/recalculation.
		mpxTask.setLevelingDelay(toMPXLevelingDelay(sourceTask.getLevelingDelay()));
		mpxTask.setLevelingCanSplit(sourceTask.isLevelingCanSplit());
		mpxTask.setLevelAssignments(sourceTask.isLevelAssignments());
		if (sourceTask.getDeadline() != 0)
			mpxTask.setDeadline(toMpxDate(sourceTask.getDeadline()));
		mpxTask.setEarnedValueMethod(EarnedValueMethod.getInstance(sourceTask.getEarnedValueMethod()));
		mpxTask.setIgnoreResourceCalendar(sourceTask.isIgnoreResourceCalendar());
		toMpxTaskBaselines(sourceTask, mpxTask);

		//2007
		mpxTask.setTotalSlack(toMPXDuration(sourceTask.getTotalSlack(), defaults));
		mpxTask.setRemainingDuration(toMPXDuration(sourceTask.getRemainingDuration(), defaults));
		if (sourceTask.getStop() != 0)
			mpxTask.setStop(toMpxDate(sourceTask.getStop()));
		
		if (sourceTask.getResume() != 0)
			mpxTask.setResume(toMpxDate(sourceTask.getResume()));

		WorkCalendar cal = sourceTask.getWorkCalendar();

		if (cal != null)
			mpxTask.setCalendar(findExportedCalendar(cal));
		if (sourceTask instanceof SubProj subproject) {
			mpxTask.set(org.mpxj.TaskField.EXTERNAL_PROJECT, Boolean.TRUE);
			mpxTask.setSubprojectFile(sourceTask.getSubprojectFile());
			mpxTask.setSubprojectTaskID(Integer.valueOf((int) sourceTask.getId()));
			mpxTask.setSubprojectReadOnly(sourceTask.isSubprojectReadOnly());
		}

		toMpxCustomFields(sourceTask.getCustomFields(),mpxTask, CustomFieldsMapper.getInstance().taskMaps, defaults);
	}

	private static void toMpxTaskBaselines(NormalTask task, Task mpxTask) {
		for (int snapshotId = 0; snapshotId <= 10; snapshotId++) {
			TaskSnapshot snapshot = (TaskSnapshot) task.getSnapshot(Integer.valueOf(snapshotId));
			if (snapshot == null || snapshot.getCurrentSchedule() == null)
				continue;
			var schedule = snapshot.getCurrentSchedule();
			if (schedule.getStart() != 0L) {
				java.time.LocalDateTime start = toMpxDate(schedule.getStart());
				if (snapshotId == 0)
					mpxTask.setBaselineStart(start);
				else
					mpxTask.setBaselineStart(snapshotId, start);
			}
			if (schedule.getFinish() != 0L) {
				java.time.LocalDateTime finish = toMpxDate(schedule.getFinish());
				if (snapshotId == 0)
					mpxTask.setBaselineFinish(finish);
				else
					mpxTask.setBaselineFinish(snapshotId, finish);
			}
			if (snapshotId == 0) {
				mpxTask.setBaselineFixedCost(Double.valueOf(snapshot.getFixedCost()));
				mpxTask.setBaselineFixedCostAccrual(AccrueType.getInstance(snapshot.getFixedCostAccrual()));
			} else {
				mpxTask.setBaselineFixedCost(snapshotId, Double.valueOf(snapshot.getFixedCost()));
				mpxTask.setBaselineFixedCostAccrual(snapshotId,
					AccrueType.getInstance(snapshot.getFixedCostAccrual()));
			}
			// A present snapshot with zero duration is a valid milestone baseline.
			org.mpxj.Duration baselineDuration = toMPXDuration(schedule.getRawDuration(), task.getProject().getDurationDefaults());
			if (snapshotId == 0)
				mpxTask.setBaselineDuration(baselineDuration);
			else
				mpxTask.setBaselineDuration(snapshotId, baselineDuration);
		}
	}

	public static void toMPXTaskTracking(NormalTask sourceTask, Task mpxTask) {
		DurationDefaults defaults = sourceTask.getProject().getDurationDefaults();
		mpxTask.setPercentageComplete(sourceTask.getPercentComplete()*100.0D);
		mpxTask.setPercentageWorkComplete(sourceTask.getPercentWorkComplete()*100.0D);
		mpxTask.setPhysicalPercentComplete(sourceTask.getPhysicalPercentComplete()*100.0D);
		if (sourceTask.getActualStart() != 0L)
			mpxTask.setActualStart(toMpxDate(sourceTask.getActualStart()));
		if (sourceTask.getActualFinish() != 0L)
			mpxTask.setActualFinish(toMpxDate(sourceTask.getActualFinish()));
		mpxTask.setActualDuration(toMPXDuration(sourceTask.getActualDuration(), defaults));
		mpxTask.setActive(!sourceTask.isInactiveTask());
		if (sourceTask.isIgnoreWarnings())
			mpxTask.set(org.mpxj.TaskField.IGNORE_WARNINGS, Boolean.TRUE);
		mpxTask.setTaskMode(sourceTask.isManuallyScheduled() ? TaskMode.MANUALLY_SCHEDULED : TaskMode.AUTO_SCHEDULED);
		if (sourceTask.isManuallyScheduled())
			mpxTask.setManualDuration(toTaskDuration(sourceTask, defaults));
	}

	/** Text in place of a manual start, finish or duration; an MPO keeps it in an entry of its own (#4211). */
	static void toMPXManualScheduleText(NormalTask sourceTask, Task mpxTask) {
		var text = sourceTask.getManualScheduleText();
		mpxTask.setStartText(removeInvalidChars(text.start()));
		mpxTask.setFinishText(removeInvalidChars(text.finish()));
		mpxTask.setDurationText(removeInvalidChars(text.duration()));
	}

	private static org.mpxj.Duration toTaskDuration(NormalTask task, DurationDefaults defaults) {
		return toMPXDuration(task.getDurationForDisplay().getEncodedMillis(), defaults);
	}

	public static void toMPXVoid(VoidNodeImpl sourceVoid, Task mpxTask) {
		int taskId = exportId(IdNamespace.TASK_ROW, sourceVoid.getId());
		mpxTask.setID(taskId);
		mpxTask.setUniqueID(exportId(IdNamespace.TASK, Long.MIN_VALUE + sourceVoid.getId()));
		mpxTask.setNull(true);
		// below is for mpxj 2007. These values need to be set
		mpxTask.setCritical(false);
		mpxTask.setTotalSlack(toMPXDuration(0, DurationDefaults.PRODUCT_DEFAULTS));

	}







	private static org.mpxj.Rate toMpxMaterialRate(Rate rate, boolean overtime) {
		double value = rate.getValue();
		if (!Double.isFinite(value) || value != 0D && (overtime || !rate.isNonTemporal()))
			throw new IllegalArgumentException("MPO cannot preserve this material cost rate");
		// Pinned MPXJ writes this marker as MSPDI rate format 8, without converting the amount to hours.
		return new org.mpxj.Rate(value, overtime ? TimeUnit.HOURS : TimeUnit.ELAPSED_MINUTES);
	}

	public static org.mpxj.Rate toMPXRate(Rate rate) {
		return toMPXRate(rate, DurationDefaults.PRODUCT_DEFAULTS);
	}

	public static org.mpxj.Rate toMPXRate(Rate rate, DurationDefaults defaults) {
		// A rate without a time unit is an amount; MPXJ writes elapsed minutes as rate format 8, unconverted.
		if (rate.isNonTemporal())
			return new org.mpxj.Rate(rate.getValue(), TimeUnit.ELAPSED_MINUTES);
		double value = rate.getValue() * Duration.timeUnitFactor(rate.getTimeUnit(), defaults);
		return new org.mpxj.Rate(value, MpxUtils.toMpxTimeUnit(rate.getTimeUnit()));
	}

	public static org.mpxj.Duration toMPXDuration(long duration) {
		return toMPXDuration(duration, DurationDefaults.PRODUCT_DEFAULTS);
	}

	public static org.mpxj.Duration toMPXDuration(long duration, DurationDefaults defaults) {
		//merge [ba296a] and [6fe45f] 
		double durationValue = Duration.getValue(duration, defaults);
		int type = Duration.getType(duration);
		if (type == com.microproject.datatype.TimeUnit.NONE)
			type = defaults.durationEnteredIn();
		TimeUnit timeUnit = MpxUtils.toMpxTimeUnit(type);
		if (timeUnit == TimeUnit.PERCENT || timeUnit == TimeUnit.ELAPSED_PERCENT) {
			durationValue = durationValue * 100.0;
		}
		return org.mpxj.Duration.getInstance(durationValue, timeUnit);


	}

	/** Converts a lag that has no owning document; every conversion of a document passes its own units. */
	public static org.mpxj.Duration toMPXDependencyLag(long lag) {
		return toMPXDependencyLag(lag, DurationDefaults.PRODUCT_DEFAULTS);
	}

	static org.mpxj.Duration toMPXDependencyLag(long lag, DurationDefaults defaults) {
		if (Duration.isPercent(lag)) {
			// MSPDI truncates LinkLag to an integer. A stored 0.29f expands to 28.999999...%.
			// Use a whole percent only if it uniquely reproduces the stored fraction on import.
			float fraction = Duration.getPercentAsDecimal(lag);
			double whole = Math.rint(fraction * 100d);
			if (whole != 0 && whole >= Integer.MIN_VALUE && whole <= Integer.MAX_VALUE
					&& matchesPercent(whole, fraction)
					&& !matchesPercent(whole - 1, fraction) && !matchesPercent(whole + 1, fraction)) {
				return org.mpxj.Duration.getInstance(whole, MpxUtils.toMpxTimeUnit(Duration.getType(lag)));
			}
			return toMPXDuration(lag, defaults);
		}
		return ExternalDuration.ofMillis(Duration.millis(lag), Duration.isElapsed(lag)).toMpxj();
	}

	private static boolean matchesPercent(double percent, float fraction) {
		return Float.compare((float) (percent / 100d), fraction) == 0;
	}

	/** Converts the engine's millisecond leveling delay to MSPDI minutes. */
	public static org.mpxj.Duration toMPXLevelingDelay(long levelingDelay) {
		// Keep an elapsed delay elapsed so reopening the file schedules it in wall-clock time.
		return ExternalDuration.ofMillis(Duration.millis(levelingDelay), Duration.isElapsed(levelingDelay)).toMpxj();
	}

	/** A resource is not its mutable outline row. Reserve imported UIDs before
	 * allocating local ones, and keep the two ID namespaces independent. */
	private static final class ResourceExportIds {
		private final Map<ResourceImpl, Integer> uids = new java.util.IdentityHashMap<>();
		private final Map<ResourceImpl, Integer> rows = new java.util.IdentityHashMap<>();
		private final java.util.Set<Integer> usedUids = new java.util.HashSet<>();
		private final java.util.Set<Integer> usedRows = new java.util.HashSet<>();
		private int nextUid = 1;
		private int nextRow = 1;

		private static long preferredUid(ResourceImpl resource) {
			long external = resource.getExternalId();
			return external > 0 ? external : resource.getUniqueId();
		}

		void reserve(List<ResourceImpl> resources) {
			for (ResourceImpl resource : resources) {
				if (resource.isDefault()) continue;
				long preferred = preferredUid(resource);
				if (preferred > 0 && preferred <= Integer.MAX_VALUE && usedUids.add((int) preferred))
					uids.put(resource, (int) preferred);
			}
			for (ResourceImpl resource : resources)
				if (!resource.isDefault()) uniqueId(resource);
		}

		int uniqueId(ResourceImpl resource) {
			return uids.computeIfAbsent(resource, key -> {
				long preferred = preferredUid(key);
				if (preferred > 0 && preferred <= Integer.MAX_VALUE && usedUids.add((int) preferred))
					return (int) preferred;
				while (!usedUids.add(nextUid)) nextUid++;
				return nextUid++;
			});
		}

		int rowId(ResourceImpl resource) {
			return rows.computeIfAbsent(resource, key -> {
				long preferred = key.getId();
				if (preferred > 0 && preferred <= Integer.MAX_VALUE && usedRows.add((int) preferred))
					return (int) preferred;
				while (!usedRows.add(nextRow)) nextRow++;
				return nextRow++;
			});
		}
	}

	private static final class ExportIdAllocator {
		private final ResourceExportIds resources = new ResourceExportIds();
		private final Map<IdNamespace, Map<Long, Integer>> idsByNamespace = HashMap.newHashMap(IdNamespace.values().length);
		private final Map<IdNamespace, Integer> nextIds = HashMap.newHashMap(IdNamespace.values().length);

		int get(IdNamespace namespace, long sourceId) {
			Map<Long, Integer> ids = idsByNamespace.get(namespace);
			if (ids == null) {
				ids = new HashMap<Long, Integer>();
				idsByNamespace.put(namespace, ids);
			}
			int nextId = nextIds.getOrDefault(namespace, Integer.valueOf(1)).intValue();
			Long key = Long.valueOf(sourceId);
			Integer existing = ids.get(key);
			if (existing != null) {
				return existing.intValue();
			}
			int value;
			if (sourceId > 0 && sourceId <= Integer.MAX_VALUE && !ids.containsValue(Integer.valueOf((int) sourceId))) {
				value = (int) sourceId;
			} else {
				while (ids.containsValue(Integer.valueOf(nextId))) {
					++nextId;
				}
				value = nextId++;
			}
			nextIds.put(namespace, Integer.valueOf(nextId));
			ids.put(key, Integer.valueOf(value));
			return value;
		}
	}

	private enum IdNamespace {
		CALENDAR,
		RESOURCE,
		RESOURCE_ROW,
		TASK_ROW,
		TASK
	}



	public static final String dateToXMLString(long time) {
		return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")
			.withZone(ZoneId.systemDefault())
			.format(Instant.ofEpochMilli(time));
	}

	/** Converts a model wall-time epoch into MPXJ's host-local date representation. */
	private static java.time.LocalDateTime toMpxDate(long modelWallTime) {
		return com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(new Date(TimeUtil.removeTimeZoneOffset(modelWallTime)));
	}

	private static void setDefaultTimes(ProjectProperties projectHeader, Project project, CalendarOption calendarOption) {
		projectHeader.setDefaultStartTime(project.getDefaultStartTime() == null
			? toMpxLocalTime(calendarOption.getDefaultStartTime()) : toMpxTimeOfDay(project.getDefaultStartTime()));
		projectHeader.setDefaultEndTime(project.getDefaultFinishTime() == null
			? toMpxLocalTime(calendarOption.getDefaultEndTime()) : toMpxTimeOfDay(project.getDefaultFinishTime()));
	}

	private static java.time.LocalTime toMpxLocalTime(GregorianCalendar modelWallClock) {
		return toMpxTimeOfDay(modelWallClock).toInstant().atZone(ZoneId.systemDefault()).toLocalTime();
	}

	private static java.time.LocalTime toMpxTimeOfDay(java.time.LocalTime time) {
		return java.time.LocalTime.of(time.getHour(), time.getMinute(), time.getSecond());
	}

	/**
	 * Converts a model time of day into the host-local date MPXJ prints as an MSPDI floating time.
	 * The reference date stays fixed because the option's own date may be a DST transition day,
	 * where the host offset at that instant would move the printed hour (#989).
	 */
	public static Date toMpxTimeOfDay(GregorianCalendar modelWallClock) {
		Calendar local = Calendar.getInstance();
		local.clear();
		local.set(2000, Calendar.JANUARY, 1, modelWallClock.get(Calendar.HOUR_OF_DAY),
			modelWallClock.get(Calendar.MINUTE), modelWallClock.get(Calendar.SECOND));
		return local.getTime();
	}

	private static String truncName(String name) {
		if (name == null)
			return null;
		if (name.length() > nameFieldWidth)
			name = name.substring(0,nameFieldWidth);
		return name;
	}
}
