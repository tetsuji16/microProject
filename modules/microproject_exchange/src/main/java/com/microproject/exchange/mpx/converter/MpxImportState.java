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
package com.microproject.exchange.mpx.converter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectFile;
import org.mpxj.ResourceAssignment;
import org.mpxj.mspdi.schema.TimephasedDataType;

import com.microproject.exchange.ImportedCalendarService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Task;

/**
 * @author Laurent Chretienneau
 *
 */
public class MpxImportState {
	private final ImportedCalendarService importedCalendars = new ImportedCalendarService();
	protected ProjectCalendar mpxStandardBaseCalendar;
	protected Map<String,ProjectCalendar> mpxBaseCalendarMap=new HashMap<String, ProjectCalendar>();
	protected Map<String,WorkCalendar> baseCalendarMap=new HashMap<String, WorkCalendar>();
	protected Map<org.mpxj.Task,Task> taskMap=new HashMap<org.mpxj.Task, Task>();
	protected Map<org.mpxj.Resource,Resource> resourceMap=new HashMap<org.mpxj.Resource, Resource>();
	protected Map<ResourceAssignment,List<TimephasedDataType>> mpxTimephasedMap;
	
	protected WorkCalendar projectBaseCalendar;
	protected String projectTitle;
	protected ResourcePool resourcePool;
	protected boolean mspdi;
	private boolean nativeMpoSnapshot;
	private boolean aggregateSnapshot;
	private final java.util.List<String> importWarnings = new java.util.ArrayList<>();

	/** Records a value of the file that this import could not keep. */
	/** XML assignments that declare a consumption per time; MPXJ also reports one where the file says nothing. */
	private java.util.Set<Long> variableRateAssignments = java.util.Set.of();
	public void setVariableRateAssignments(java.util.Set<Long> ids) { variableRateAssignments = ids; }
	public boolean declaresVariableRate(Long assignmentId) { return variableRateAssignments.contains(assignmentId); }
	public void addImportWarning(String warning) { importWarnings.add(warning); }
	/** Assignments whose overtime could not be kept as the file states it; they are named together. */
	private final java.util.Set<com.microproject.model.assignment.Assignment> overtimeNotKept = new java.util.HashSet<>();
	public void addOvertimeNotKept(com.microproject.model.assignment.Assignment assignment) { overtimeNotKept.add(assignment); }
	public boolean isOvertimeNotKept(com.microproject.model.assignment.Assignment assignment) {
		return overtimeNotKept.contains(assignment);
	}
	/** Assignments whose overtime contradicts their work and was therefore not taken over. */
	private final java.util.Set<String> ignoredOvertime = new java.util.LinkedHashSet<>();
	public void addIgnoredOvertime(String name) {
		ignoredOvertime.add(name);
		addImportWarning(ignoredOvertimeWarning(java.util.List.of(name)));
	}
	public java.util.Set<String> getIgnoredOvertime() { return ignoredOvertime; }
	public static String ignoredOvertimeWarning(java.util.Collection<String> names) {
		return java.text.MessageFormat.format(
			com.microproject.i18n.Messages.getString("Message.overtimeInconsistent"), String.join(", ", names));
	}
	/** Amounts of the file that could not be kept, each named once; they are reported together. */
	private final java.util.Set<String> lostAmounts = new java.util.LinkedHashSet<>();
	public void addLostAmount(String lost) { lostAmounts.add(lost); }
	public java.util.List<String> drainLostAmounts() {
		var result = java.util.List.copyOf(lostAmounts);
		lostAmounts.clear();
		return result;
	}
	public java.util.List<String> drainImportWarnings() {
		var result = java.util.List.copyOf(importWarnings);
		importWarnings.clear();
		return result;
	}

	public boolean isAggregateSnapshot() { return aggregateSnapshot; }
	public void setAggregateSnapshot(boolean value) { aggregateSnapshot = value; }
	protected ProjectFile mpxProjectFile;
	private final List<Runnable> postScheduleValidations = new ArrayList<>();
	private Map<Long, RawMspdiAssignmentWork> rawMspdiAssignmentWork = Map.of();
	private Map<Long, Map<Integer, List<RawMspdiWorkInterval>>> rawMspdiAssignmentBaselineWork = Map.of();
	private Map<Long, Map<Integer, List<RawMspdiCostInterval>>> rawMspdiAssignmentBaselineCost = Map.of();
	private Map<Long, Map<Integer, RawMspdiAssignmentBaseline>> rawMspdiAssignmentBaselines = Map.of();
	private Map<Long, Map<Integer, RawMspdiTaskBaseline>> rawMspdiTaskBaselines = Map.of();
	private Map<Long, RawMspdiResourceRates> rawMspdiResourceRates = Map.of();
	private Map<Long, Map<RateRowKey, RawMspdiRateRow>> rawMspdiRateRows = Map.of();
	private Map<Long, List<RawMpoMaterialRate>> rawMpoMaterialRates = Map.of();
	private Map<Long, RawMpoMaterialAssignment> rawMpoMaterialAssignments = Map.of();

	public record RawMspdiWorkInterval(int type, long start, long finish, long work, boolean omitted) {
		public RawMspdiWorkInterval(int type, long start, long finish, long work) { this(type, start, finish, work, false); }
	}
	public record RawMspdiCostInterval(int type, long start, long finish, double cost) { }
	public record RawMspdiAssignmentBaseline(Long start, Long finish, Long work) { }
	public record RawMspdiTaskBaseline(Long durationMillis, Integer durationFormat, Double fixedCost,
			Long workMillis) { }
	/** Exact native XML rate amount with model-clock bounds; null means the open interval boundary. */
	public record RawMpoMaterialRate(int table, Long effectiveStart, Long effectiveEnd, double standardRate,
			double costPerUse) { }

	public record RawMspdiResourceRates(com.microproject.datatype.Rate standardRate,
		com.microproject.datatype.Rate overtimeRate, Double costPerUse) { }

	/** A resource's dated rate row: the table (A-E as 0-4) and the start, null before any date. */
	public record RateRowKey(int table, Long effectiveStart) { }

	public record RawMspdiRateRow(com.microproject.datatype.Rate standardRate,
		com.microproject.datatype.Rate overtimeRate) { }

	/** MSPDI assignment baseline work Type values: 4, then 16 + 6 per slot. */
	public static int assignmentBaselineWorkType(int slot) {
		if (slot < 0 || slot > 10) throw new IllegalArgumentException("Invalid baseline slot: " + slot);
		return slot == 0 ? 4 : 16 + (slot - 1) * 6;
	}

	/** MSPDI assignment baseline cost Type values immediately follow each work type. */
	public static int assignmentBaselineCostType(int slot) {
		return assignmentBaselineWorkType(slot) + 1;
	}

	/** MSPDI task baseline work Type values: 9, then 18 + 6 per slot; the cost value follows each. */
	public static int taskBaselineWorkType(int slot) {
		return slot == 0 ? 9 : assignmentBaselineWorkType(slot) + 2;
	}

	/** MSPDI resource baseline work Type values: 7, then 20 + 6 per slot; the cost value follows each. */
	public static int resourceBaselineWorkType(int slot) {
		return slot == 0 ? 7 : assignmentBaselineWorkType(slot) + 4;
	}
	public record RawMspdiAssignmentWork(Long start, Long finish, Long stop, Long work, Long actualWork,
		Long remainingWork, List<RawMspdiWorkInterval> intervals, boolean explicitUnassignedResource) {
		public RawMspdiAssignmentWork(Long start, Long finish, Long stop, Long work, Long actualWork,
			Long remainingWork, List<RawMspdiWorkInterval> intervals) {
			this(start, finish, stop, work, actualWork, remainingWork, intervals, false);
		}
		public RawMspdiAssignmentWork {
			intervals = List.copyOf(intervals);
		}
	}

	public void setRawMspdiAssignmentWork(Map<Long, RawMspdiAssignmentWork> values) {
		rawMspdiAssignmentWork = Map.copyOf(values);
	}
	public RawMspdiAssignmentWork getRawMspdiAssignmentWork(Long uid) {
		return uid == null ? null : rawMspdiAssignmentWork.get(uid);
	}
	public void setRawMspdiAssignmentBaselineWork(
		Map<Long, Map<Integer, List<RawMspdiWorkInterval>>> values) {
		Map<Long, Map<Integer, List<RawMspdiWorkInterval>>> copy = new HashMap<>();
		values.forEach((uid, slots) -> {
			Map<Integer, List<RawMspdiWorkInterval>> slotCopy = new HashMap<>();
			slots.forEach((slot, intervals) -> slotCopy.put(slot, List.copyOf(intervals)));
			copy.put(uid, Map.copyOf(slotCopy));
		});
		rawMspdiAssignmentBaselineWork = Map.copyOf(copy);
	}
	public List<RawMspdiWorkInterval> getRawMspdiAssignmentBaselineWork(Long uid, int slot) {
		Map<Integer, List<RawMspdiWorkInterval>> slots = uid == null ? null
			: rawMspdiAssignmentBaselineWork.get(uid);
		return slots == null ? null : slots.get(Integer.valueOf(slot));
	}
	public void setRawMspdiAssignmentBaselineCost(
		Map<Long, Map<Integer, List<RawMspdiCostInterval>>> values) {
		Map<Long, Map<Integer, List<RawMspdiCostInterval>>> copy = new HashMap<>();
		values.forEach((uid, slots) -> {
			Map<Integer, List<RawMspdiCostInterval>> slotCopy = new HashMap<>();
			slots.forEach((slot, intervals) -> slotCopy.put(slot, List.copyOf(intervals)));
			copy.put(uid, Map.copyOf(slotCopy));
		});
		rawMspdiAssignmentBaselineCost = Map.copyOf(copy);
	}
	public List<RawMspdiCostInterval> getRawMspdiAssignmentBaselineCost(Long uid, int slot) {
		Map<Integer, List<RawMspdiCostInterval>> slots = uid == null ? null
			: rawMspdiAssignmentBaselineCost.get(uid);
		return slots == null ? null : slots.get(Integer.valueOf(slot));
	}
	public void setRawMspdiAssignmentBaselines(
		Map<Long, Map<Integer, RawMspdiAssignmentBaseline>> values) {
		Map<Long, Map<Integer, RawMspdiAssignmentBaseline>> copy = new HashMap<>();
		values.forEach((uid, baselines) -> copy.put(uid, Map.copyOf(baselines)));
		rawMspdiAssignmentBaselines = Map.copyOf(copy);
	}
	public boolean hasRawMspdiAssignmentBaselines(Long uid) {
		return uid != null && rawMspdiAssignmentBaselines.containsKey(uid);
	}
	public RawMspdiAssignmentBaseline getRawMspdiAssignmentBaseline(Long uid, int slot) {
		Map<Integer, RawMspdiAssignmentBaseline> slots = uid == null ? null
			: rawMspdiAssignmentBaselines.get(uid);
		return slots == null ? null : slots.get(Integer.valueOf(slot));
	}
	public void setRawMspdiTaskBaselines(Map<Long, Map<Integer, RawMspdiTaskBaseline>> values) {
		Map<Long, Map<Integer, RawMspdiTaskBaseline>> copy = new HashMap<>();
		values.forEach((uid, baselines) -> copy.put(uid, Map.copyOf(baselines)));
		rawMspdiTaskBaselines = Map.copyOf(copy);
	}
	public RawMspdiTaskBaseline getRawMspdiTaskBaseline(Long uid, int slot) {
		Map<Integer, RawMspdiTaskBaseline> baselines = uid == null ? null : rawMspdiTaskBaselines.get(uid);
		return baselines == null ? null : baselines.get(Integer.valueOf(slot));
	}
	public void setRawMspdiRateRows(Map<Long, Map<RateRowKey, RawMspdiRateRow>> values) {
		rawMspdiRateRows = Map.copyOf(values);
	}
	public RawMspdiRateRow getRawMspdiRateRow(Long uid, int table, Long effectiveStart) {
		Map<RateRowKey, RawMspdiRateRow> rows = uid == null ? null : rawMspdiRateRows.get(uid);
		return rows == null ? null : rows.get(new RateRowKey(table, effectiveStart));
	}

	public void setRawMspdiResourceRates(Map<Long, RawMspdiResourceRates> values) {
		rawMspdiResourceRates = Map.copyOf(values);
	}
	public RawMspdiResourceRates getRawMspdiResourceRates(Long uid) {
		return uid == null ? null : rawMspdiResourceRates.get(uid);
	}
	
	public void setRawMpoMaterialRates(Map<Long, List<RawMpoMaterialRate>> values) {
		rawMpoMaterialRates = Map.copyOf(values);
	}
	public List<RawMpoMaterialRate> getRawMpoMaterialRates(Long resourceUid) {
		return resourceUid == null ? List.of() : rawMpoMaterialRates.getOrDefault(resourceUid, List.of());
	}
	public record RawMpoMaterialAssignment(double quantity, long start, long finish, long actualStart,
			long actualFinish, long stop) { }
	public void setRawMpoMaterialAssignments(Map<Long, RawMpoMaterialAssignment> values) {
		rawMpoMaterialAssignments = Map.copyOf(values);
	}
	public RawMpoMaterialAssignment getRawMpoMaterialAssignment(Integer assignmentUid) {
		return assignmentUid == null ? null : rawMpoMaterialAssignments.get(Long.valueOf(assignmentUid.longValue()));
	}

	public ResourcePool getResourcePool() {
		return resourcePool;
	}
	public void setResourcePool(ResourcePool resourcePool) {
		this.resourcePool = resourcePool;
	}
	public ProjectCalendar getMpxStandardBaseCalendar() {
		return mpxStandardBaseCalendar;
	}
	public void setMpxStandardBaseCalendar(ProjectCalendar mpxStandardBaseCalendar) {
		this.mpxStandardBaseCalendar = mpxStandardBaseCalendar;
	}
	public String getProjectTitle() {
		return projectTitle;
	}
	public void setProjectTitle(String projectTitle) {
		this.projectTitle = projectTitle;
	}
	/**
	 * Returns the microproject-native calendar bridge used during import.
	 * Base calendars are registered into the global CalendarService through it.
	 */
	public ImportedCalendarService getImportedCalendarService() {
		return importedCalendars;
	}
	/** Discard only conversion lookups for the prior input, not import configuration. */
	public void resetCalendarMappings() {
		importedCalendars.clearImportedCalendars();
		mpxBaseCalendarMap.clear();
		baseCalendarMap.clear();
		mpxStandardBaseCalendar = null;
		projectBaseCalendar = null;
	}

	public WorkCalendar getProjectBaseCalendar() {
		return projectBaseCalendar;
	}
	public void setProjectBaseCalendar(WorkCalendar projectBaseCalendar) {
		this.projectBaseCalendar = projectBaseCalendar;
	}
	
	public void mapBaseCalendar(WorkCalendar calendar,ProjectCalendar mpxCalendar){
		mpxBaseCalendarMap.put(mpxCalendar.getName(),mpxCalendar);
		baseCalendarMap.put(calendar.getName(),calendar);
	}
	public void registerImportedCalendar(WorkCalendar calendar, ProjectCalendar mpxCalendar) {
		if (calendar == null) {
			throw new IllegalArgumentException("calendar must not be null");
		}
		if (mpxCalendar == null) {
			throw new IllegalArgumentException("mpxCalendar must not be null");
		}
		if (calendar == projectBaseCalendar) {
			return;
		}
		importedCalendars.addImportedCalendar((WorkingCalendar) calendar, mpxCalendar);
		mapBaseCalendar(calendar, mpxCalendar);
	}
	public ProjectCalendar getMappedMpxBaseCalendar(String calendarName){
		return mpxBaseCalendarMap.get(calendarName);
	}
	public WorkCalendar getMappedBaseCalendar(String calendarName){
		return baseCalendarMap.get(calendarName);
	}
	/**
	 * Resolves a previously imported microproject calendar for the given MPXJ calendar.
	 */
	public WorkCalendar getImportedCalendar(ProjectCalendar mpxCalendar){
		return importedCalendars.findImportedCalendar(mpxCalendar);
	}
	
	public void mapTask(org.mpxj.Task mpxTask, Task task){
		taskMap.put(mpxTask,task);
	}
	public Task getTask(org.mpxj.Task mpxTask){
		return taskMap.get(mpxTask);
	}

	public void mapResource(org.mpxj.Resource mpxResource, Resource resource){
		resourceMap.put(mpxResource,resource);
	}
	public Resource getResource(org.mpxj.Resource mpxResource){
		return resourceMap.get(mpxResource);
	}
	private Map<Long, com.microproject.model.resource.ResourceType.Kind> nativeResourceKinds = Map.of();

	/** The kinds an MPO file keeps outside its MSPDI content, by resource UID. */
	public void setNativeResourceKinds(Map<Long, com.microproject.model.resource.ResourceType.Kind> kinds) {
		nativeResourceKinds = Map.copyOf(kinds);
	}
	public com.microproject.model.resource.ResourceType.Kind getNativeResourceKind(Integer resourceUid) {
		return resourceUid == null ? null : nativeResourceKinds.get(Long.valueOf(resourceUid.longValue()));
	}
	public boolean isNativeMpoSnapshot() {
		return nativeMpoSnapshot;
	}
	public void setNativeMpoSnapshot(boolean nativeMpoSnapshot) {
		this.nativeMpoSnapshot = nativeMpoSnapshot;
	}

	public boolean isMspdi() {
		return mspdi;
	}
	public void setMspdi(boolean mspdi) {
		this.mspdi = mspdi;
	}
	public Map<ResourceAssignment, List<TimephasedDataType>> getMpxTimephasedMap() {
		return mpxTimephasedMap;
	}
	public void initializeMpxTimephasedMap() {
		postScheduleValidations.clear();
		int assignmentCount = mpxProjectFile == null ? 0 : mpxProjectFile.getResourceAssignments().size();
		mpxTimephasedMap = new HashMap<>(mapCapacity(assignmentCount));
	}
	public void addPostScheduleValidation(Runnable validation) {
		if (validation == null) {
			throw new IllegalArgumentException("validation must not be null");
		}
		postScheduleValidations.add(validation);
	}
	public void validatePostSchedule() {
		List<Runnable> validations = List.copyOf(postScheduleValidations);
		postScheduleValidations.clear();
		for (Runnable validation : validations) {
			validation.run();
		}
	}
	public ProjectFile getMpxProjectFile() {
		return mpxProjectFile;
	}
	public void setMpxProjectFile(ProjectFile mpxProjectFile) {
		this.mpxProjectFile = mpxProjectFile;
		int taskCount = mpxProjectFile == null ? 0 : mpxProjectFile.getTasks().size();
		int resourceCount = mpxProjectFile == null ? 0 : mpxProjectFile.getResources().size();
		taskMap = new HashMap<>(mapCapacity(taskCount));
		resourceMap = new HashMap<>(mapCapacity(resourceCount));
	}

	private static int mapCapacity(int expectedSize) {
		if (expectedSize <= 12) return 16;
		long capacity = ((long) expectedSize * 4 + 2) / 3;
		return (int) Math.min(1L << 30, capacity);
	}

}
