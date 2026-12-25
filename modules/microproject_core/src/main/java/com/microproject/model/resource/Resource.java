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

import com.microproject.datatype.CanSupplyRateUnit;
import com.microproject.datatype.RateFormat;
import com.microproject.field.CustomFields;
import com.microproject.node.hierarchy.BelongsToHierarchy;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.HasAssignments;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.assignment.TimeDistributedFields;
import com.microproject.model.assignment.UsageDetailFields;
import com.microproject.model.assignment.timesheet.UpdatesFromTimesheet;
import com.microproject.model.availability.AvailabilityTable;
import com.microproject.model.calendar.HasBaseCalendar;
import com.microproject.model.calendar.HasCalendar;
import com.microproject.model.costing.Cost;
import com.microproject.model.costing.Accrual;
import com.microproject.model.costing.CostRateTable;
import com.microproject.model.costing.EarnedValueFields;
import com.microproject.model.costing.EarnedValueValues;
import com.microproject.model.key.HasKey;
import com.microproject.model.task.BelongsToDocument;
import com.microproject.model.task.HasNotes;
import com.microproject.persistence.data.DataObject;


/**
 * @stereotype thing 
 */
public interface Resource extends HasCalendar, HasKey, BelongsToDocument, Cost, HasAssignments, ResourceSpecificFields, HasTimeDistributedData, TimeDistributedFields, UsageDetailFields,EarnedValueValues, EarnedValueFields, HasNotes, HasBaseCalendar, DataObject, CanSupplyRateUnit,RateFormat.FixedCostContext,Cloneable, BelongsToHierarchy, CustomFields, UpdatesFromTimesheet {
    /**
     * @associates <{com.microproject.model.resource.ResourceType}>
     */
    /** @deprecated use {@link #getResourceTypeKind()} for typed access. */
    @Deprecated
    public int getResourceType();
    /** @deprecated use {@link #setResourceTypeKind(ResourceType.Kind)} for typed access. */
    @Deprecated
    public void setResourceType(int resourceType);
    /** Implementations without booking metadata retain the historical committed-resource behavior. */
    default BookingType.Kind getBookingTypeKind() {
        return BookingType.Kind.COMMITTED;
    }
    default ResourceType.Kind getResourceTypeKind() {
        return ResourceType.Kind.fromCode(getResourceType());
    }
    default void setResourceTypeKind(ResourceType.Kind resourceType) {
        setResourceType(java.util.Objects.requireNonNull(resourceType, "resourceType").code());
    }
    default boolean hasResourceType(ResourceType.Kind resourceType) {
        return getResourceType() == java.util.Objects.requireNonNull(resourceType, "resourceType").code();
    }
    @Override default boolean isFixedCostRate() { return isMaterial() || isCost(); }
    @Override default boolean isReadOnlyOvertimeRate(com.microproject.field.FieldContext context) { return isMaterial() && getOvertimeRate().getValue() == 0D; }
    public int getAccrueAt();
    public void setAccrueAt(int accrueAt);
    /** Type-safe view of the persisted accrual code. */
    default Accrual.Kind getAccrueAtKind() {
        return Accrual.Kind.fromCode(getAccrueAt());
    }
    /** Stores the enum's stable compatibility code. */
    default void setAccrueAtKind(Accrual.Kind accrueAt) {
        if (accrueAt == null) throw new IllegalArgumentException("accrueAt must not be null");
        setAccrueAt(accrueAt.code());
    }
    
    public CostRateTable getCostRateTable(int costRateIndex);
    default CostRateTable getCostRateTable(com.microproject.model.costing.CostRateIndex.Kind costRateIndex) {
        return getCostRateTable(java.util.Objects.requireNonNull(costRateIndex, "costRateIndex").code());
    }
    public void addAssignment(Assignment assignment);
    public void removeAssignment(Assignment assignment);
    public double getMaximumUnits();
    /**
     * @link aggregation
     * @supplierCardinality 0..* 
     */
    /*# com.microproject.model.assignment.Assignment lnkAssignment; */
    /*# com.microproject.model.costing.Accrual lnkAccrual; */
	public AvailabilityTable getAvailabilityTable();
	public RateFormat getRateFormat(); 
	public boolean isAssignment(); // for formulas
	public String getResourceName(); // for formulas
	public boolean isUser();
	boolean isAssignedToSomeProject();

}
