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
package com.microproject.model.costing;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.datatype.RateFormat;
import com.microproject.field.FieldContext;
import com.microproject.interval.InvalidValueObjectForIntervalException;
import com.microproject.interval.ValueObjectForInterval;
import com.microproject.interval.ValueObjectForIntervalTable;
/**
 * Standard and overtime cost rates are expressesed as cost/millisecond
 * Fixed cost is a simple scalar value, not a value.
 */
public class CostRate extends ValueObjectForInterval implements Cost, RateFormat.FixedCostContext {
	static final long serialVersionUID = 1726666221119L;
	transient Rate standardRate = new Rate();
	transient Rate overtimeRate = new Rate();
	double costPerUse = 0.0;
	/**
	 * @param i
	 */
	public CostRate(ValueObjectForIntervalTable table, long start) {
		super(table,start);
	}

	/**
	 * @return Returns the costPerUse.
	 */
	public double getCostPerUse() {
		return costPerUse;
	}

	/**
	 * @param costPerUse The costPerUse to set.
	 */
	public void setCostPerUse(double costPerUse) {
		this.costPerUse = costPerUse;
	}

	/**
	 * @return Returns the overtimeRate.
	 */
	public Rate getOvertimeRate() {
		return overtimeRate;
	}

	/**
	 * @param overtimeRate The overtimeRate to set.
	 */
	public void setOvertimeRate(Rate overtimeRate) {
		this.overtimeRate = isFixedCostRate() ? fixedRate(overtimeRate, true) : overtimeRate;
	}

	/**
	 * @return Returns the standardRate.
	 */
	public Rate getStandardRate() {
		return standardRate;
	}

	/**
	 * @param standardRate The standardRate to set.
	 */
	public void setStandardRate(Rate standardRate) {
		this.standardRate = isFixedCostRate() ? fixedRate(standardRate, false) : standardRate;
	}

	public long getEffectiveDate() {
		return getStart();
	}

	public void setEffectiveDate(long effectiveDate) throws InvalidValueObjectForIntervalException {
		table.adjustStart(effectiveDate,this);
	}

	public boolean isReadOnlyEffectiveDate(FieldContext fieldContext) {
		return this.isDefault();
	}

	public boolean fieldHideOvertimeRate(FieldContext fieldContext) {
		return isReadOnlyOvertimeRate(fieldContext);
	}

	@Override public boolean isReadOnlyOvertimeRate(FieldContext fieldContext) {
		// Old POD files may contain a non-applicable material overtime rate.
		// Keep it visible and editable solely until the user explicitly clears it.
		return isMaterialResource() && overtimeRate.getValue() == 0D;
	}

	private boolean isMaterialResource() {
		return table instanceof CostRateTable costTable && costTable.isMaterialResource();
	}

	private Rate fixedRate(Rate rate, boolean overtime) {
		double value = java.util.Objects.requireNonNull(rate, "rate").getValue();
		boolean material = isMaterialResource();
		if (material && overtime && value != 0D)
			throw new IllegalArgumentException(Messages.getString("ResourceType.materialOvertime"));
		if (!Double.isFinite(value) || value != 0D && !rate.isNonTemporal())
			throw new IllegalArgumentException(Messages.getString(material ? "ResourceType.materialPrice" : "ResourceType.invalidPriceAmount"));
		// The row owns its immutable-by-convention fixed amount, not the caller's mutable Rate.
		return new Rate(value == 0D ? 0D : value, TimeUnit.NON_TEMPORAL);
	}

	/** Exact raw checkpoint for rolling back a resource-type transaction, including object identity. */
	public static final class RateCheckpoint {
		private final Rate standard, overtime;
		private final double standardValue, overtimeValue;
		private final int standardUnit, overtimeUnit;
		private RateCheckpoint(CostRate row) {
			standard = row.standardRate;
			overtime = row.overtimeRate;
			standardValue = standard.getValue();
			overtimeValue = overtime.getValue();
			standardUnit = standard.getTimeUnit();
			overtimeUnit = overtime.getTimeUnit();
		}
		public Rate standardCopy() { return new Rate(standardValue, standardUnit); }
		public Rate overtimeCopy() { return new Rate(overtimeValue, overtimeUnit); }
	}

	public RateCheckpoint captureRates() { return new RateCheckpoint(this); }

	/** Compensation for an aborted edit; do not reinterpret any old raw units or amounts. */
	public void restoreRates(RateCheckpoint checkpoint) {
		checkpoint.standard.setValue(checkpoint.standardValue);
		checkpoint.standard.setTimeUnit(checkpoint.standardUnit);
		checkpoint.overtime.setValue(checkpoint.overtimeValue);
		checkpoint.overtime.setTimeUnit(checkpoint.overtimeUnit);
		standardRate = checkpoint.standard;
		overtimeRate = checkpoint.overtime;
	}

	/** The actual pool wrapper, not the resource currently selected in a dialog. */
	public ResourceImpl owningResource() {
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			if (!(table instanceof CostRateTable costTable) || costTable.owner() == null) return null;
			var owner = costTable.owner();
			var pool = owner.getResourcePool();
			if (pool == null || costTable.getList().stream().noneMatch(row -> row == this)) return null;
			boolean attachedTable = false;
			for (int i = 0; i < com.microproject.configuration.Settings.NUM_COST_RATES; i++)
				if (owner.getCostRateTableIfPresent(i) == costTable) { attachedTable = true; break; }
			if (!attachedTable) return null;
			for (var value : pool.getResourceList())
				if (value instanceof ResourceImpl resource && resource.getGlobalResource() == owner) return resource;
			return null;
		});
	}

	private static CostRate rowFor(Object object) {
		if (object instanceof CostRate row) return row;
		if (object instanceof ResourceImpl resource) {
			var table = resource.getCostRateTableIfPresent(0);
			return table == null ? null : (CostRate) table.findCurrent();
		}
		return null;
	}

	private static boolean rateField(String field) {
		return "Field.standardRate".equals(field) || "Field.overtimeRate".equals(field);
	}

	private boolean invalidFixedRate(boolean overtime) {
		if (!isFixedCostRate()) return false;
		Rate rate = overtime ? overtimeRate : standardRate;
		double value = rate.getValue();
		return !Double.isFinite(value) || value != 0D && (!rate.isNonTemporal() || overtime && isMaterialResource());
	}

	/** Capture only a supported field's actual malformed legacy value before the validated edit. */
	public static LegacyRateRepair captureLegacyRepair(Object object, String field) {
		if (!rateField(field)) return null;
		CostRate row = rowFor(object);
		boolean overtime = "Field.overtimeRate".equals(field);
		return row != null && row.invalidFixedRate(overtime) ? new LegacyRateRepair(row, field, overtime) : null;
	}

	/** Two exact rate values held only by the Undo edit that repaired this very row. */
	public static final class LegacyRateRepair {
		private final CostRate row;
		private final String field;
		private final boolean overtime, material;
		private final ResourceImpl owner;
		private final Rate before;
		private Rate after;

		private LegacyRateRepair(CostRate row, String field, boolean overtime) {
			this.row = row;
			this.field = field;
			this.overtime = overtime;
			this.material = row.isMaterialResource();
			this.owner = row.owningResource();
			before = copy(current());
		}

		private Rate current() { return overtime ? row.overtimeRate : row.standardRate; }
		private static Rate copy(Rate rate) { return new Rate(rate.getValue(), rate.getTimeUnit()); }

		/** No capability exists until the ordinary validated setter has actually repaired the old value. */
		public LegacyRateRepair completed() {
			if (!row.isFixedCostRate() || row.isMaterialResource() != material
					|| row.invalidFixedRate(overtime) || before.equals(current())) return null;
			after = copy(current());
			return this;
		}

		public LegacyRateReplay undoReplay() { return new LegacyRateReplay(this, true); }
		public LegacyRateReplay redoReplay() { return new LegacyRateReplay(this, false); }
	}

	/** Unforgeable through normal field input; valid only for the exact captured value, row and direction. */
	public static final class LegacyRateReplay {
		private final LegacyRateRepair repair;
		private final boolean undo;
		private LegacyRateReplay(LegacyRateRepair repair, boolean undo) {
			this.repair = repair;
			this.undo = undo;
		}

		public boolean canApply(Object object, String field) {
			CostRate row = rowFor(object);
			Rate expected = undo ? repair.after : repair.before;
			Rate replacement = undo ? repair.before : repair.after;
			return row == repair.row && repair.field.equals(field) && expected != null && replacement != null
				&& row.isFixedCostRate() && row.isMaterialResource() == repair.material
				&& row.owningResource() == repair.owner && expected.equals(repair.current())
				&& row.table instanceof CostRateTable costTable
				&& costTable.getList().stream().anyMatch(value -> value == row);
		}

		public void apply(Object object, String field) {
			if (!canApply(object, field))
				throw new IllegalStateException(Messages.getString("ResourceType.rateHistoryChanged"));
			Rate restored = LegacyRateRepair.copy(undo ? repair.before : repair.after);
			if (repair.overtime) repair.row.overtimeRate = restored;
			else repair.row.standardRate = restored;
		}
	}

	@Override public Object clone() {
		CostRate clone = (CostRate) super.clone();
		clone.standardRate = (Rate) standardRate.clone();
		clone.overtimeRate = (Rate) overtimeRate.clone();
		return clone;
	}


	@Override
	public boolean isFixedCostRate() {
		return table instanceof CostRateTable costTable && costTable.isFixedCostResource();
	}

	/** Only implied/explicit zero rates follow the owning row's material or work context. */
	void useZeroRateUnit(int unit) {
		standardRate = withZeroUnit(standardRate, unit);
		overtimeRate = withZeroUnit(overtimeRate, unit);
	}

	private static Rate withZeroUnit(Rate rate, int unit) {
		return rate != null && rate.getValue() == 0D && rate.getTimeUnit() != unit ? new Rate(0D, unit) : rate;
	}

	private void writeObject(ObjectOutputStream s) throws IOException {
	    s.defaultWriteObject();
	    standardRate.serialize(s);
	    overtimeRate.serialize(s);
	}
	private void readObject(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    s.defaultReadObject();
	    standardRate=Rate.deserialize(s);
	    overtimeRate=Rate.deserialize(s);
	}


}

