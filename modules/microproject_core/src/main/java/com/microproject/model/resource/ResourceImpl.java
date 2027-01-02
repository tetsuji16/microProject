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
package com.microproject.model.resource;


import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.Date;
import java.util.List;
import java.util.Set;


import com.microproject.transaction.ModelMemento;
import com.microproject.algorithm.ReverseQuery;
import com.microproject.algorithm.TimeIteratorGenerator;
import com.microproject.algorithm.buffer.CalculatedValues;
import com.microproject.association.AssociationList;
import com.microproject.user.ApplicationUser;
import com.microproject.user.UserUtil;
import com.microproject.configuration.CircularDependencyException;
import com.microproject.configuration.Configuration;
import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.ImageLink;
import com.microproject.datatype.Rate;
import com.microproject.datatype.RateFormat;
import com.microproject.document.Document;
import com.microproject.field.CustomFields;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.IndicatorSource;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.interval.InvalidValueObjectForIntervalException;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.availability.AvailabilityTable;
import com.microproject.model.availability.HasAvailability;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.costing.CostRateTable;
import com.microproject.model.key.HasKey;
import com.microproject.model.task.ImportedBaselinePeriod;
import com.microproject.model.task.AccessControlPolicy;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
/**
 * This class is used to hold resources assigned to a project.  Currently everything delegates to the global resource's values.
 * In the future, some fields such as costs and availability should be overridable on he porject level.
 */
public class ResourceImpl implements Resource, HasAvailability, IndicatorSource, ModelMemento.SharedAcrossDocuments {
	static final long serialVersionUID = 9485792329492L;
	private static ResourceImpl UNASSIGNED = null;
	private static final AssignmentStatusMatcher IN_PROGRESS_MATCHER = new AssignmentStatusMatcher() {
		public boolean matches(Assignment assignment) {
			return assignment.inProgress();
		}
	};
	private static final AssignmentStatusMatcher UNSTARTED_MATCHER = new AssignmentStatusMatcher() {
		public boolean matches(Assignment assignment) {
			return assignment.isUnstarted();
		}
	};
	private static final AssignmentStatusMatcher COMPLETE_MATCHER = new AssignmentStatusMatcher() {
		public boolean matches(Assignment assignment) {
			return assignment.isComplete();
		}
	};

	private Set<Field> getReadOnlyUserFields() {
		return ReadOnlyUserFields.VALUE;
	}

	/** Lazily resolves configuration fields without exposing mutable process-global state. */
	private static final class ReadOnlyUserFields {
		private static final Set<Field> VALUE = Collections.singleton(
				Configuration.getFieldFromId("Field.name"));
	}
	public long getEarliestAssignmentStart() {
		return globalResource.getEarliestAssignmentStart();
	}
	public boolean hasActiveAssignment(long start, long end) {
		return globalResource.hasActiveAssignment(start, end);
	}
	/**
	 * @return
	 */
	@Override
	public boolean isSharedAcrossDocuments() {
		return this == UNASSIGNED;
	}

	public static Resource getUnassignedInstance() {
		if (UNASSIGNED == null) {
			UNASSIGNED = new ResourceImpl((EnterpriseResource) EnterpriseResource.getUnassignedInstance());
		}
		return UNASSIGNED;
	}

	transient EnterpriseResource globalResource = null;
	private int bookingType = BookingType.Kind.COMMITTED.code();

//Methods not in EnterpriseResources
	/** @deprecated use {@link #getBookingTypeKind()} for typed access. */
	@Deprecated
	public int getBookingType() {
		return bookingType;
	}
	public BookingType.Kind getBookingTypeKind() {
		return BookingType.Kind.fromCode(bookingType);
	}
	public void setBookingTypeKind(BookingType.Kind bookingType) {
		this.bookingType = java.util.Objects.requireNonNull(bookingType, "bookingType").code();
	}
	/** @deprecated use {@link #setBookingTypeKind(BookingType.Kind)} for typed access. */
	@Deprecated
	public void setBookingType(int bookingType) {
		this.bookingType = bookingType;
	}
	/**
	 * @return Returns the availabilityTable.
	 */
	public AvailabilityTable getAvailabilityTable() {
		return globalResource.getAvailabilityTable();
	}
	public void setAvailableFrom(long availableFrom) throws InvalidValueObjectForIntervalException {
		getAvailabilityTable().setAvailableFrom(availableFrom);
	}
	public void setAvailableTo(long availableTo) {
		getAvailabilityTable().setAvailableTo(availableTo);
	}
	public boolean isReadOnlyAvailableFrom(FieldContext fieldContext) {
		return true;
	}
	public boolean isReadOnlyAvailableTo(FieldContext fieldContext) {
		return true;
	}

	public long getAvailableFrom() {
		return getAvailabilityTable().getAvailableFrom();
	}
	public long getAvailableTo() {
		return getAvailabilityTable().getAvailableTo();
	}
	public double getMaximumUnits() {
		return getAvailabilityTable().getMaximumUnits();
	}
	public void setMaximumUnits(double maxUnits) {
		getAvailabilityTable().setMaximumUnits(maxUnits);
	}


	public ResourceImpl() {
	}

	/**
	 * @param pool
	 */
	public ResourceImpl(EnterpriseResource globalResource) {
		this.globalResource = globalResource;
	}


// Delegated methods

	public static Consumer<Object> forAllAssignments(Consumer<Object> visitor) {
		return EnterpriseResource.forAllAssignments(visitor);
	}
	public double actualCost(long start, long end) {
		return globalResource.actualCost(start, end);
	}
	public long actualWork(long start, long end) {
		return globalResource.actualWork(start, end);
	}
	public double acwp(long start, long end) {
		return globalResource.acwp(start, end);
	}
	public void addAssignment(Assignment assignment) {
		globalResource.addAssignment(assignment);
		addInTeam();
	}
	public double bac(long start, long end) {
		return globalResource.bac(start, end);
	}
	public double baselineCost(long start, long end) {
		return globalResource.baselineCost(start, end);
	}
	public long baselineWork(long start, long end) {
		return globalResource.baselineWork(start, end);
	}
	public double bcwp(long start, long end) {
		return globalResource.bcwp(start, end);
	}
	public double bcws(long start, long end) {
		return globalResource.bcws(start, end);
	}
	public void buildReverseQuery(ReverseQuery reverseQuery) {
		globalResource.buildReverseQuery(reverseQuery);
	}
	public long calcActiveAssignmentDuration(WorkCalendar workCalendar) {
		return globalResource.calcActiveAssignmentDuration(workCalendar);
	}
	public void calcDataBetween(Object type, TimeIteratorGenerator generator,
			CalculatedValues values) {
		globalResource.calcDataBetween(type, generator, values);
	}
	public Collection childrenToRollup() {
		return globalResource.childrenToRollup();
	}
	public double cost(long start, long end) {
		return globalResource.cost(start, end);
	}
	public boolean fieldHideActualCost(FieldContext fieldContext) {
		return globalResource.fieldHideActualCost(fieldContext);
	}
	public boolean fieldHideActualWork(FieldContext fieldContext) {
		return globalResource.fieldHideActualWork(fieldContext);
	}
	@Override
	public boolean hideEarnedValueFields(FieldContext context) {
		return globalResource.hideEarnedValueFields(context);
	}

	public boolean fieldHideAcwp(FieldContext fieldContext) {
		return globalResource.fieldHideAcwp(fieldContext);
	}
	public boolean fieldHideBac(FieldContext fieldContext) {
		return globalResource.fieldHideBac(fieldContext);
	}
	public boolean fieldHideBaselineCost(int numBaseline,FieldContext fieldContext) {
		return globalResource.fieldHideBaselineCost(numBaseline,fieldContext);
	}
	public boolean fieldHideBaselineWork(int numBaseline,FieldContext fieldContext) {
		return globalResource.fieldHideBaselineWork(numBaseline,fieldContext);
	}
	public boolean fieldHideBcwp(FieldContext fieldContext) {
		return globalResource.fieldHideBcwp(fieldContext);
	}
	public boolean fieldHideBcws(FieldContext fieldContext) {
		return globalResource.fieldHideBcws(fieldContext);
	}
	public boolean fieldHideCost(FieldContext fieldContext) {
		return globalResource.fieldHideCost(fieldContext);
	}
	public boolean fieldHideRemainingCost(FieldContext fieldContext) {
		return globalResource.fieldHideRemainingCost(fieldContext);
	}
	public boolean fieldHideCpi(FieldContext fieldContext) {
		return globalResource.fieldHideCpi(fieldContext);
	}
	public boolean fieldHideCv(FieldContext fieldContext) {
		return globalResource.fieldHideCv(fieldContext);
	}
	public boolean fieldHideCvPercent(FieldContext fieldContext) {
		return globalResource.fieldHideCvPercent(fieldContext);
	}
	public boolean fieldHideEac(FieldContext fieldContext) {
		return globalResource.fieldHideEac(fieldContext);
	}
	public boolean fieldHideSpi(FieldContext fieldContext) {
		return globalResource.fieldHideSpi(fieldContext);
	}
	public boolean fieldHideSv(FieldContext fieldContext) {
		return globalResource.fieldHideSv(fieldContext);
	}
	public boolean fieldHideSvPercent(FieldContext fieldContext) {
		return globalResource.fieldHideSvPercent(fieldContext);
	}
	public boolean fieldHideTcpi(FieldContext fieldContext) {
		return globalResource.fieldHideTcpi(fieldContext);
	}
	public boolean fieldHideVac(FieldContext fieldContext) {
		return globalResource.fieldHideVac(fieldContext);
	}
	public boolean fieldHideRemainingWork(FieldContext fieldContext) {
		return globalResource.fieldHideRemainingWork(fieldContext);
	}	public boolean fieldHideWork(FieldContext fieldContext) {
		return globalResource.fieldHideWork(fieldContext);
	}
	public Assignment findAssignment(Resource resource) {
		return globalResource.findAssignment(resource);
	}
	public Assignment findAssignment(Task task) {
		return globalResource.findAssignment(task);
	}
	public void forEachWorkingInterval(Consumer<Object> visitor, boolean mergeWorking,
			WorkCalendar workCalendar) {
		globalResource.forEachWorkingInterval(visitor, mergeWorking,
				workCalendar);
	}
	public int getAccrueAt() {
		return globalResource.getAccrueAt();
	}
	public double getActualCost(FieldContext fieldContext) {
		return globalResource.getActualCost(fieldContext);
	}
	public long getActualWork(FieldContext fieldContext) {
		return globalResource.getActualWork(fieldContext);
	}
	public double getAcwp(FieldContext fieldContext) {
		return globalResource.getAcwp(fieldContext);
	}
	public AssociationList getAssignments() {
		return globalResource.getAssignments();
	}
	public double getBac(FieldContext fieldContext) {
		return globalResource.getBac(fieldContext);
	}
	public double getBaselineCost(int numBaseline, FieldContext fieldContext) {
		return globalResource.getBaselineCost(numBaseline, fieldContext);
	}
	public long getBaselineWork(int numBaseline, FieldContext fieldContext) {
		return globalResource.getBaselineWork(numBaseline, fieldContext);
	}
	public double getBcwp(FieldContext fieldContext) {
		return globalResource.getBcwp(fieldContext);
	}
	public double getBcws(FieldContext fieldContext) {
		return globalResource.getBcws(fieldContext);
	}
	public double getCost(FieldContext fieldContext) {
		return globalResource.getCost(fieldContext);
	}
	public double getCostPerUse() {
		return globalResource.getCostPerUse();
	}
	public CostRateTable getCostRateTable(int costRateIndex) {
		return globalResource.getCostRateTable(costRateIndex);
	}
	public CostRateTable getCostRateTableIfPresent(int costRateIndex) {
		return globalResource.getCostRateTableIfPresent(costRateIndex);
	}
	public double getCpi(FieldContext fieldContext) {
		return globalResource.getCpi(fieldContext);
	}
	public Date getCreated() {
		return globalResource.getCreated();
	}
	public double getCv(FieldContext fieldContext) {
		return globalResource.getCv(fieldContext);
	}
	public double getCvPercent(FieldContext fieldContext) {
		return globalResource.getCvPercent(fieldContext);
	}
	public Document getDocument() {
		return globalResource.getDocument();
	}
	public double getEac(FieldContext fieldContext) {
		return globalResource.getEac(fieldContext);
	}
	public WorkCalendar getEffectiveWorkCalendar() {
		return globalResource.getEffectiveWorkCalendar();
	}
	public String getGroup() {
		return globalResource.getGroup();
	}
	public long getId() {
		return globalResource.getId();
	}
	public long getExternalId() {
		return globalResource.getExternalId();
	}
	public String getInitials() {
		return globalResource.getInitials();
	}
	public String getName() {
		return globalResource.getName();
	}
	public String getName(FieldContext context) {
		return globalResource.getName(context);
	}
	public String getNotes() {
		return globalResource.getNotes();
	}
	public Rate getOvertimeRate() {
		return globalResource.getOvertimeRate();
	}
	public String getPhonetics() {
		return globalResource.getPhonetics();
	}
	public String getRbsCode() {
		return globalResource.getRbsCode();
	}
	public double getRemainingOvertimeCost() {
		return globalResource.getRemainingOvertimeCost();
	}
	public long getRemainingWork(FieldContext fieldContext) {
		return globalResource.getRemainingWork(fieldContext);
	}
	public ResourcePool getResourcePool() {
		return globalResource.getResourcePool();
	}
	public int getResourceType() {
		return globalResource.getResourceType();
	}
	public int getSchedulingType() {
		return globalResource.getSchedulingType();
	}
	public double getSpi(FieldContext fieldContext) {
		return globalResource.getSpi(fieldContext);
	}
	public double getCsi(FieldContext fieldContext) {
		return globalResource.getCsi(fieldContext);
	}
	public Rate getStandardRate() {
		return globalResource.getStandardRate();
	}
	public double getSv(FieldContext fieldContext) {
		return globalResource.getSv(fieldContext);
	}
	public double getSvPercent(FieldContext fieldContext) {
		return globalResource.getSvPercent(fieldContext);
	}
	public double getTcpi(FieldContext fieldContext) {
		return globalResource.getTcpi(fieldContext);
	}
	public long getUniqueId() {
		return globalResource.getUniqueId();
	}
	public double getVac(FieldContext fieldContext) {
		return globalResource.getVac(fieldContext);
	}
	public long getWork(FieldContext fieldContext) {
		return globalResource.getWork(fieldContext);
	}
	public WorkCalendar getWorkCalendar() {
		return globalResource.getWorkCalendar();
	}
	// Equality is identity by design (no equals override): distinct ResourceImpl instances
	// sharing one global resource are not equal. Delegating hashCode keeps them in the same
	// bucket, which is consistent with identity equals.
	public int hashCode() {
		return globalResource.hashCode();
	}
	public boolean isAssignment() {
		return globalResource.isAssignment();
	}
	public boolean isEffortDriven() {
		return globalResource.isEffortDriven();
	}
	public boolean isReadOnlyEffortDriven(FieldContext fieldContext) {
		return globalResource.isReadOnlyEffortDriven(fieldContext);
	}
	public long remainingWork(long start, long end) {
		return globalResource.remainingWork(start, end);
	}
	public void removeAssignment(Assignment assignment) {
		globalResource.removeAssignment(assignment);
	}
	public void setAccrueAt(int accrueAt) {
		globalResource.setAccrueAt(accrueAt);
	}
	public void setCostPerUse(double costPerUse) {
		globalResource.setCostPerUse(costPerUse);
	}
	public void setCreated(Date created) {
		globalResource.setCreated(created);
	}
	public void setEffortDriven(boolean effortDriven) {
		globalResource.setEffortDriven(effortDriven);
	}
	public void setGroup(String group) {
		globalResource.setGroup(group);
	}
	public void setId(long id) {
	    if (globalResource!=null) globalResource.setId(id);
	}
	public void setExternalId(long id) {
	    if (globalResource!=null) globalResource.setExternalId(id);
	}
	public void setInitials(String initials) {
		globalResource.setInitials(initials);
	}
	public void setName(String name) {
		if (globalResource!=null) globalResource.setName(name);
	}
	public void setNotes(String notes) {
		globalResource.setNotes(notes);
	}
	public void setOvertimeRate(Rate overtimeRate) {
		globalResource.setOvertimeRate(overtimeRate);
	}
	public void setPhonetics(String phonetics) {
		globalResource.setPhonetics(phonetics);
	}
	public void setRbsCode(String wbsCode) {
		globalResource.setRbsCode(wbsCode);
	}
	public void setResourceType(int resourceType) {
		globalResource.setResourceType(resourceType);
	}
	public void setSchedulingType(int schedulingType) {
		globalResource.setSchedulingType(schedulingType);
	}
	public void setStandardRate(Rate standardRate) {
		globalResource.setStandardRate(standardRate);
	}
	public void setUniqueId(long id) {
		if (globalResource!=null) globalResource.setUniqueId(id);
	}
	public void setWorkCalendar(WorkCalendar workCalendar) {
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			WorkCalendar previous = globalResource.getWorkCalendar();
			if (previous instanceof WorkingCalendar oldCalendar) oldCalendar.removeObjectUsing(this);
			globalResource.setWorkCalendar(workCalendar);
			if (workCalendar instanceof WorkingCalendar newCalendar) newCalendar.addObjectUsing(this);
		});
	}
	public String toString() {
		return globalResource.toString();
	}
	public void updateAssignment(Assignment modified) {
		globalResource.updateAssignment(modified);
	}
	public long work(long start, long end) {
		return globalResource.work(start, end);
	}
	public String getEmailAddress() {
		return globalResource.getEmailAddress();
	}
	public void setEmailAddress(String emailAddress) {
		globalResource.setEmailAddress(emailAddress);
	}
	public String getMaterialLabel() {
		return globalResource.getMaterialLabel();
	}
	public void setMaterialLabel(String materialLabel) {
		globalResource.setMaterialLabel(materialLabel);
	}
	public boolean isReadOnlyMaterialLabel(FieldContext fieldContext) {
		return globalResource.isReadOnlyMaterialLabel(fieldContext);
	}
	public String getUserAccount() {
		return globalResource.getUserAccount();
	}
	public final void setUserAccount(String userAccount) {
		globalResource.setUserAccount(userAccount);
	}

	public boolean isInactive() {
		return globalResource.isInactive();
	}
	public boolean isGeneric() {
		return globalResource.isGeneric();
	}
	public void setInactive(boolean inactive) {
		globalResource.setInactive(inactive);
	}
	public void setGeneric(boolean generic) {
		globalResource.setGeneric(generic);
	}
	/**
	 * @return
	 */
	public long getEffectiveDate() {
		return globalResource.getEffectiveDate();
	}
	/**
	 * @return
	 */
	public boolean isReadOnlyEffectiveDate(FieldContext fieldContext) {
		return globalResource.isReadOnlyEffectiveDate(fieldContext);
	}
	/**
	 * @param effectiveDate
	 */
	public void setEffectiveDate(long effectiveDate) throws InvalidValueObjectForIntervalException{
		globalResource.setEffectiveDate(effectiveDate);
	}

	public boolean isDefault(){
	    return this==UNASSIGNED;
	}

    public EnterpriseResource getGlobalResource() {
        return globalResource;
    }
    public void setGlobalResource(EnterpriseResource globalResource) {
        this.globalResource = globalResource;
    }


	private void writeObject(ObjectOutputStream s) throws IOException {
	    s.defaultWriteObject();
	}
	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    s.defaultReadObject();
	}

	public Object clone(){
		try {
			ResourceImpl resource=(ResourceImpl)super.clone();
			resource.globalResource=(EnterpriseResource)globalResource.clone();
			if (resource.getWorkCalendar() instanceof WorkingCalendar calendar) calendar.addObjectUsing(resource);
			return resource;
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}
	/** Baseline periods a file stated on this resource itself; kept for saving, never added to any value. */
	public List<ImportedBaselinePeriod> getImportedBaselinePeriods() {
		return importedBaselinePeriods == null ? List.of() : importedBaselinePeriods;
	}

	public void setImportedBaselinePeriods(List<ImportedBaselinePeriod> periods) {
		importedBaselinePeriods = List.copyOf(periods);
	}

	public void cleanClone(){
		globalResource.cleanClone();
	}



	/**
	 * @return
	 */
	public WorkCalendar getBaseCalendar() {
		return globalResource.getBaseCalendar();
	}
	/**
	 * @param baseCalendar
	 * @throws CircularDependencyException
	 */
	public void setBaseCalendar(WorkCalendar baseCalendar) throws CircularDependencyException {
		globalResource.setBaseCalendar(baseCalendar);
	}
	public boolean isReadOnlyWork(FieldContext fieldContext) {
		return globalResource.isReadOnlyWork(fieldContext);
	}
	public void setWork(long work, FieldContext fieldContext) {
		globalResource.setWork(work, fieldContext);
	}
	public boolean isReadOnlyActualWork(FieldContext fieldContext) {
		return globalResource.isReadOnlyActualWork(fieldContext);
	}
	public boolean isReadOnlyRemainingWork(FieldContext fieldContext) {
		return globalResource.isReadOnlyRemainingWork(fieldContext);
	}
	public void setActualWork(long actualWork, FieldContext fieldContext) {
		globalResource.setActualWork(actualWork, fieldContext);
	}
	public void setRemainingWork(long remainingWork, FieldContext fieldContext) {
		globalResource.setRemainingWork(remainingWork, fieldContext);
	}
	public double getActualFixedCost(FieldContext fieldContext) {
		return globalResource.getActualFixedCost(fieldContext);
	}
	public boolean fieldHideActualFixedCost(FieldContext fieldContext) {
		return globalResource.fieldHideActualFixedCost(fieldContext);
	}
	public double fixedCost(long start, long end) {
		return globalResource.fixedCost(start, end);
	}

	/**
	 * @param start
	 * @param end
	 * @return
	 */
	public double actualFixedCost(long start, long end) {
		return globalResource.actualFixedCost(start, end);
	}
	/**
	 * @param fieldContext
	 * @return
	 */
	public double getFixedCost(FieldContext fieldContext) {
		return globalResource.getFixedCost(fieldContext);
	}
	/**
	 * @param fieldContext
	 * @return
	 */
	public boolean isReadOnlyFixedCost(FieldContext fieldContext) {
		return globalResource.isReadOnlyFixedCost(fieldContext);
	}

	public boolean isReadOnly(){
		return false; //roles
	}

	/**
	 * @param fixedCost
	 * @param fieldContext
	 */
	public void setFixedCost(double fixedCost, FieldContext fieldContext) {
		globalResource.setFixedCost(fixedCost, fieldContext);
	}
	public String getTimeUnitLabel() {
		return globalResource.getTimeUnitLabel();
	}
	public boolean fieldHideOvertimeRate(FieldContext fieldContext) {
		return globalResource.fieldHideOvertimeRate(fieldContext);
	}
	public boolean fieldHideMaximumUnits(FieldContext fieldContext) {
		return fieldHideOvertimeRate(fieldContext);
	}
	public boolean fieldHideBaseCalendar(FieldContext fieldContext) {
		return globalResource.fieldHideBaseCalendar(fieldContext);
	}
	public boolean isLabor() {
		return globalResource.isLabor();
	}
	public boolean hasLaborAssignment() {
		return globalResource.hasLaborAssignment();
	}
	public double getRemainingCost(FieldContext fieldContext) {
		return globalResource.getRemainingCost(fieldContext);
	}

	public static Predicate<Object> instanceofPredicate() {
		return Resource.class::isInstance;
	}
	public void invalidateAssignmentCalendars() {
		globalResource.invalidateAssignmentCalendars();
	}
	public Document invalidateCalendar() {
		return globalResource.invalidateCalendar();
	}
	@Override
	public Document getCalendarOwnerDocument() {
		return globalResource == null ? null : globalResource.getCalendarOwnerDocument();
	}
	public boolean isMaterial() {
		return globalResource.isMaterial();
	}
	public boolean isMe() {
		return globalResource.isMe();
	}
	public boolean isWork() {
		return globalResource.isWork();
	}
	public boolean isCost() {
		return globalResource.isCost();
	}
	public long getParentId(int outlineNumber) {
		NodeModel model= getResourcePool().getResourceOutline(outlineNumber);
		if (model == null)
			return 0;
		Node node = model.getParent(model.search(this));
		Object impl = node.getImpl();
		if (impl instanceof HasKey hasKey)
			return hasKey.getId();
		return 0;
	}

	public boolean isParent() {
		NodeModel model= getResourcePool().getResourceOutline();
		return model.hasChildren(model.search(this));
	}
	public double getCustomCost(int i) {
		return globalResource.getCustomCost(i);
	}
	public long getCustomDate(int i) {
		return globalResource.getCustomDate(i);
	}
	public long getCustomDuration(int i) {
		return globalResource.getCustomDuration(i);
	}
	public CustomFields getCustomFields() {
		return globalResource.getCustomFields();
	}
	public long getCustomFinish(int i) {
		return globalResource.getCustomFinish(i);
	}
	public boolean getCustomFlag(int i) {
		return globalResource.getCustomFlag(i);
	}
	public double getCustomNumber(int i) {
		return globalResource.getCustomNumber(i);
	}
	public long getCustomStart(int i) {
		return globalResource.getCustomStart(i);
	}
	public String getCustomText(int i) {
		return globalResource.getCustomText(i);
	}
	public void setCustomCost(int i, double cost) {
		globalResource.setCustomCost(i, cost);
	}
	public void setCustomDate(int i, long date) {
		globalResource.setCustomDate(i, date);
	}
	public void setCustomDuration(int i, long duration) {
		globalResource.setCustomDuration(i, duration);
	}
	public void setCustomFinish(int i, long finish) {
		globalResource.setCustomFinish(i, finish);
	}
	public void setCustomFlag(int i, boolean flag) {
		globalResource.setCustomFlag(i, flag);
	}
	public void setCustomNumber(int i, double number) {
		globalResource.setCustomNumber(i, number);
	}
	public void setCustomStart(int i, long start) {
		globalResource.setCustomStart(i, start);
	}
	public void setCustomText(int i, String text) {
		globalResource.setCustomText(i, text);
	}
	public boolean applyTimesheet(Collection<?> fieldArray, long timesheetUpdateDate) {
		return globalResource.applyTimesheet(fieldArray, timesheetUpdateDate);
	}
	public long getLastTimesheetUpdate() {
		return globalResource.getLastTimesheetUpdate();
	}
	public int getTimesheetStatus() {
		return globalResource.getTimesheetStatus();
	}
	public boolean isPendingTimesheetUpdate() {
		return globalResource.isPendingTimesheetUpdate();
	}
	public String getTimesheetStatusName() {
		return globalResource.getTimesheetStatusName();
	}

	private transient boolean dirty;
	public boolean isDirty() {
		return dirty;
	}
	public void setDirty(boolean dirty) {
		this.dirty = dirty;
	}
	public long getFinishOffset() {
		return globalResource.getFinishOffset();
	}
	public long getStartOffset() {
		return globalResource.getStartOffset();
	}
	public RateFormat getRateFormat(){
		return globalResource.getRateFormat();
	}
	public String getResourceName(){
		return globalResource.getResourceName();
	}
	public ImageLink getBudgetStatusIndicator() {
		return globalResource.getBudgetStatusIndicator();
	}
	public ImageLink getScheduleStatusIndicator() {
		return globalResource.getScheduleStatusIndicator();
	}

	public boolean inProgress(){
		return anyAssignmentMatches(IN_PROGRESS_MATCHER);
	}

	public boolean isUnstarted(){
		return anyAssignmentMatches(UNSTARTED_MATCHER);
	}
	public boolean isComplete(){
		return allAssignmentsMatch(COMPLETE_MATCHER);
	}

	public boolean isReadOnly(Field f) {
		// roles
		boolean roleField="Field.userRole".equals(f.getId());
		if (!roleField&&globalResource.isReadOnly()) return true;

		if (!isUser())
			return false;
		return getReadOnlyUserFields().contains(f);
	}

	public boolean isUser() {
		return globalResource.isUser();
	}

	public boolean renumber(boolean localOnly){
		return globalResource.renumber(localOnly);
	}
	public boolean isAssignedToSomeProject() {
		return globalResource.isAssignedToSomeProject();
	}



	private transient List<ImportedBaselinePeriod> importedBaselinePeriods;
	private transient int role;

	public int getRole() {
		return role;
	}
	public void setRole(int role) {
		if (this.role!=role){
			int defaultRole=getDefaultRole();
			if (globalResource!=null){
				if((!isExternal()&&role!=defaultRole)||(isExternal()&&role!=ApplicationUser.INACTIVE)){
					ResourcePool resourcePool=getResourcePool();
					if (resourcePool!=null){
						List<Project> projects=resourcePool.getProjects();
						if (projects!=null&&projects.size()>0){
							Project project=projects.iterator().next();
							Field field=FieldDictionary.getInstance().getFieldFromId("Field.accessControlPolicy");
							if (field != null)
								field.setValue(project, project, AccessControlPolicy.Kind.RESTRICTED.code());
						}
					}
				}
			}
			this.role = role;
		}
	}


	public int getExtendedRole(){ //more information for field combo
		return UserUtil.toExtendedRole(role,  isUser());
	}
	public void setExtendedRole(int role){
		setRole(UserUtil.toNormalRole(role));
	}
	public boolean isReadOnlyExtendedRole(FieldContext fieldContext) { // moved out of spreadsheet model
		return true;
	}

	public int getLicense(){
		return globalResource.getLicense();
	}


	public Set<Integer> getAuthorizedRoles() {
		return globalResource.getAuthorizedRoles();
	}
	public void setAuthorizedRoles(Set<Integer> authorizedRoles) {
		globalResource.setAuthorizedRoles(authorizedRoles);
	}
	public <T> void filterRoles(List<T> keys,List<?> values){
		globalResource.filterRoles(keys, values);
	}

	public int getDefaultRole() {
		return globalResource.getDefaultRole();
	}
	public void setDefaultRole(int defaultRole) {
		globalResource.setDefaultRole(defaultRole);
	}


	@Override
	public IndicatorSource getIndicators() {
		return this;
	}


	public boolean isInTeam(){
		return getRole()!=ApplicationUser.INACTIVE || getAssignments().size()>0;
	}

	public boolean isInactiveLicense(){
		return globalResource.isInactiveLicense();
	}

	public boolean isExternal(){
		return globalResource.isExternal();
	}

	public boolean isAdministrator(){
		return globalResource.isAdministrator();
	}

	public boolean isRoleAllowed(int role){
		if (role==ApplicationUser.INACTIVE&&getAssignments().size()>0) return false;
		return true;
	}

	public void addInTeam(){
		if (!isRoleAllowed(getRole())) setRole(isUser()?ApplicationUser.TEAM_MEMBER:ApplicationUser.TEAM_RESOURCE);
	}

	public void setServerMeta(Object o){
		globalResource.setServerMeta(o);
	}

	public Object getServerMeta(){
		return globalResource.getServerMeta();
	}
	public boolean isLocal() {
		return globalResource.isLocal();
	}
	public void setLocal(boolean local) {
		globalResource.setLocal(local);
	}

	private boolean anyAssignmentMatches(AssignmentStatusMatcher matcher) {
		for (Object candidate : getAssignments()) {
			if (matcher.matches((Assignment) candidate))
				return true;
		}
		return false;
	}

	private boolean allAssignmentsMatch(AssignmentStatusMatcher matcher) {
		for (Object candidate : getAssignments()) {
			if (!matcher.matches((Assignment) candidate))
				return false;
		}
		return true;
	}

	private interface AssignmentStatusMatcher {
		boolean matches(Assignment assignment);
	}

}
