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
package com.microproject.model.assignment;

import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.CanSupplyRateUnit;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.document.Document;
import com.microproject.field.Field;
import com.microproject.model.key.HasKey;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.Resource;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.task.BelongsToDocument;
import com.microproject.model.task.Task;
import com.microproject.util.ClassUtils;

/**
 * Used to enter new assignments in dialog
 */
public class AssignmentEntry implements HasRequestDemandType, BelongsToDocument,CanSupplyRateUnit {
	HasAssignments resource;
	ArrayList<Assignment> assignments;
	Document document;

	private static Field rateFieldInstance = null;
	public static Field getRateField() {
		if (rateFieldInstance == null)
			rateFieldInstance = Configuration.getFieldFromId("Field.assignmentEntryRate");
		return rateFieldInstance;
	}

	private static Field costAmountFieldInstance = null;
	public static Field getCostAmountField() {
		if (costAmountFieldInstance == null)
			costAmountFieldInstance = Configuration.getFieldFromId("Field.assignmentEntryCostAmount");
		return costAmountFieldInstance;
	}


	/**
	 * 
	 */
	public AssignmentEntry(HasAssignments resource, ArrayList<Assignment> assignments, Document document) {
		this.resource = resource;
		this.assignments = assignments;
		this.document = document;
	}
	
	public String getName() {
		return ((HasKey) resource).getName();
	}
	
	/** @deprecated use {@link #setRequestDemandKind(RequestDemandType.Kind)}. */
	@Deprecated
	@SuppressWarnings("deprecation")
	public void setRequestDemandType(int requestDemandType) {
		if (!isAssigned()) //requestDemand type only settable if already assigned 
			return;
		for (Assignment assignment : assignments) {
			assignment.setRequestDemandType(requestDemandType);
		}
	}

	@Override
	public void setRequestDemandKind(RequestDemandType.Kind kind) {
		if (!isAssigned())
			return;
		RequestDemandType.Kind value = java.util.Objects.requireNonNull(kind, "kind");
		for (Assignment assignment : assignments) {
			assignment.setRequestDemandKind(value);
		}
	}

	/** @deprecated use {@link #getRequestDemandKind()} for typed access. */
	@Deprecated
	public int getRequestDemandType() {
		Integer commonRequestDemandType = (Integer)Assignment.getRequestDemandTypeField().getCommonValue(assignments,false,false);
		if (commonRequestDemandType == null)
			return RequestDemandType.Kind.NONE.code();
		else
			return commonRequestDemandType.intValue();
	}
	
	private boolean isAssignmentListEmpty() {
		return (assignments == null) || assignments.size() == 0;
	}
	
	public Rate getRate() {
		Rate commonValue = (Rate) Assignment.getRateField().getCommonValue(assignments,false,false);
		if (commonValue == null) {
			if (isAssignmentListEmpty()) {
				if (getResource().isLabor())
					return ClassUtils.defaultRate;
				else
					return ClassUtils.defaultUnitlessRate;
			} else
				return ClassUtils.RATE_MULTIPLE_VALUES;
		}
		else {
			return commonValue;
		}
	}

	/** Cost-resource rows use assignment units as the stored amount (cost per use is one). */
	public double getCostAmount() {
		if (!isCostResource() || isAssignmentListEmpty()) return 0D;
		double amount = assignments.getFirst().getCost(null);
		for (Assignment assignment : assignments)
			if (Double.compare(amount, assignment.getCost(null)) != 0) return 0D;
		return amount;
	}

	public void setCostAmount(double amount) {
		if (!Double.isFinite(amount) || amount < 0D)
			throw new IllegalArgumentException("Cost amount must be a finite nonnegative amount");
		if (!isCostResource() || isAssignmentListEmpty()) return;
		var changes = new java.util.LinkedHashMap<Assignment, Double>();
		for (Assignment assignment : assignments) {
			// Re-entering the displayed amount must not round-trip units or create an undo edit.
			if (Double.compare(amount, assignment.getCost(null)) == 0) continue;
			double unitCost = costPerAssignmentUnit(assignment);
			double units = amount / unitCost;
			if (!(unitCost > 0D) || !Double.isFinite(unitCost) || !Double.isFinite(units))
				throw new IllegalStateException("This cost resource has no editable assignment rate");
			changes.put(assignment, units);
		}
		if (changes.isEmpty()) return;
		var before = new java.util.LinkedHashMap<Assignment, Object>();
		var after = new java.util.LinkedHashMap<Assignment, Object>();
		for (Assignment assignment : changes.keySet()) before.put(assignment, assignment.backupDetail());
		try {
			changes.forEach(Assignment::forceUnits);
			for (Assignment assignment : changes.keySet()) after.put(assignment, assignment.backupDetail());
		} catch (RuntimeException | Error failure) {
			before.forEach(Assignment::restoreDetail);
			throw failure;
		}
		if (document instanceof com.microproject.model.task.Project project && project.getUndoController() != null)
			project.getUndoController().getEditSupport().postEdit(
				new com.microproject.undo.AssignmentDetailStateEdit(before, after));
	}

	/** Converts a displayed amount to the units used by the existing cost model. */
	public void assignCostAmount(double amount, java.util.function.DoubleConsumer assign) {
		if (!Double.isFinite(amount) || amount < 0D)
			throw new IllegalArgumentException("Cost amount must be a finite nonnegative amount");
		if (!(resource instanceof ResourceImpl resourceImpl) || !isCostResource())
			throw new IllegalStateException("Only cost resources accept assignment amounts");
		double unitCost = staticCostPerUnit(resourceImpl);
		if (unitCost == 0D && canInitializeCostPerUse(resourceImpl)) {
			resourceImpl.setCostPerUse(1D);
			try {
				assign.accept(amount);
			} finally {
				if (resourceImpl.getAssignments().isEmpty()) resourceImpl.setCostPerUse(0D);
			}
			return;
		}
		if (!(unitCost > 0D) || !Double.isFinite(unitCost))
			throw new IllegalStateException("This cost resource has no editable assignment rate");
		double units = amount / unitCost;
		if (!Double.isFinite(units)) throw new IllegalArgumentException("Cost amount exceeds the unit range");
		assign.accept(units);
	}

	/** Assignment units are not applicable to a cost resource. */
	public boolean isReadOnlyRate() {
		return isCostResource();
	}

	/** Only cost-resource rows accept an assignment amount. */
	public boolean isReadOnlyCostAmount() {
		return !isEditableCostAmount();
	}

	public boolean isCostResource() {
		return resource instanceof Resource actual && actual.isCost();
	}

	public boolean hasMixedCostAmounts() {
		if (!isCostResource() || assignments == null || assignments.size() < 2) return false;
		double first = assignments.getFirst().getCost(null);
		return assignments.stream().anyMatch(assignment -> Double.compare(first, assignment.getCost(null)) != 0);
	}

	public boolean isEditableCostAmount() {
		if (!isCostResource()) return false;
		if (assignments != null && !assignments.isEmpty())
			return assignments.stream().allMatch(assignment -> costPerAssignmentUnit(assignment) > 0D);
		if (resource instanceof ResourceImpl resourceImpl)
			return staticCostPerUnit(resourceImpl) > 0D || canInitializeCostPerUse(resourceImpl);
		return false;
	}

	private double costPerAssignmentUnit(Assignment assignment) {
		double units = assignment.getUnits();
		if (units != 0D) {
			double currentUnitCost = assignment.getCost(null) / units;
			if (currentUnitCost > 0D && Double.isFinite(currentUnitCost)) return currentUnitCost;
		}
		return assignment.getResource() instanceof ResourceImpl resourceImpl ? staticCostPerUnit(resourceImpl) : 0D;
	}

	private static double staticCostPerUnit(ResourceImpl resource) {
		var rates = resource.getCostRateTable(CostRateIndex.Kind.A).getList();
		if (rates.size() != 1 || !(rates.getFirst() instanceof CostRate rate)) return 0D;
		return rate.getStandardRate().getValue() + rate.getCostPerUse();
	}

	private static boolean canInitializeCostPerUse(ResourceImpl resource) {
		if (!resource.getAssignments().isEmpty()) return false;
		var rates = resource.getCostRateTable(CostRateIndex.Kind.A).getList();
		if (rates.size() != 1 || !(rates.getFirst() instanceof CostRate rate)) return false;
		return rate.getStandardRate().getValue() == 0D && rate.getCostPerUse() == 0D;
	}
	
	public void setRate(Rate rate) throws ParseException {
		int timeUnit = rate.getTimeUnit();
		for (Assignment assignment : assignments) {
			if (timeUnit != TimeUnit.NON_TEMPORAL)
				if (assignment.isLabor()) {
					assignment.adjustRemainingUnits(rate.getValue(), 0, true, false);
					assignment.forceUnits(rate.getValue());
				} else
					assignment.setRate(rate);
			else
				assignment.forceUnits(rate.getValue());
			assignment.setRateUnit(timeUnit);
			Assignment.getRateField().fireEvent(assignment, this,null); // update assignment rows
		}
	}
	
	public boolean isAssigned() {
		return assignments != null && assignments.size() > 0;
	}

	public int getAssignmentCount() {
		if (assignments == null)
			return 0;
		return assignments.size();
	}
	
	/**
	 * Given a list of tasks, the assignments list will be filled to contain those assignments which
	 * refer to a task in the taskList
	 * @param taskList
	 */
	public void setAssignmentsFromTaskList(List<?> taskList) {
		assignments = null;
		for (Object value : taskList) {
			if (!(value instanceof Task task))
				continue;
			Assignment assignment = resource.findAssignment(task);
			if (assignment != null) {
				if (assignments == null)
					assignments = new ArrayList<>(taskList.size());
				assignments.add(assignment);
			}
		}
		
	}
	
	public HasAssignments getResource() {
		return resource;
	}


	public Document getDocument() {
		return document;
	}


	public String getTimeUnitLabel() {
		return ((CanSupplyRateUnit)resource).getTimeUnitLabel();
	}
	
	public boolean isMaterial() {
		return ((CanSupplyRateUnit)resource).isMaterial();
	}
	

	
}
