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
import java.io.Serializable;
import java.util.ArrayList;

import com.microproject.configuration.Settings;
import com.microproject.datatype.Rate;
import com.microproject.field.FieldContext;
import com.microproject.interval.InvalidValueObjectForIntervalException;

/**
 * 
 */
public class CostRateTables implements Cost, Serializable, Cloneable {
	private static final long serialVersionUID = 4257382829617648117L;

	/** @deprecated use {@link CostRateIndex.Kind#A} at typed boundaries. */
	@Deprecated public static final int DEFAULT = CostRateIndex.Kind.A.code();
	protected CostRateTable[] costRateTableArray;
	String[] names = null;
	private transient boolean materialResource;
	private transient boolean costResource;
	private transient com.microproject.model.resource.EnterpriseResource owner;

	/** Rebind the transient owner after frozen-format loading or cloning. */
	public void bindOwner(com.microproject.model.resource.EnterpriseResource owner) {
		this.owner = owner;
		for (CostRateTable table : costRateTableArray)
			if (table != null) table.bindOwner(owner);
	}

	public void setRateContext(boolean materialResource, boolean costResource) {
		this.materialResource = materialResource;
		this.costResource = costResource;
		for (CostRateTable table : costRateTableArray)
			if (table != null) table.setRateContext(materialResource, costResource);
	}


	String getName(int index) {
		if (names == null) {
			names = Settings.COST_RATE_NAMES.split(";", -1);
		}
		return names[index];
	}
	public CostRateTable getCostRateTable(int index) {
		if (costRateTableArray[index] == null) {
			CostRateTable table = new CostRateTable(getName(index));
			table.setRateContext(materialResource, costResource);
			table.bindOwner(owner);
			costRateTableArray[index] = table;
		}
		return costRateTableArray[index];
	}
	/** Returns a configured table without lazily creating an empty one. */
	public CostRateTable getCostRateTableIfPresent(int index) {
		return costRateTableArray[index];
	}
	public CostRateTable getCostRateTable(CostRateIndex.Kind index) {
		return getCostRateTable(java.util.Objects.requireNonNull(index, "index").code());
	}
	
	public Object clone(){ 
		try {
			CostRateTables c=(CostRateTables)super.clone();
			c.owner = null;
			c.names = names == null ? null : names.clone();
			if (costRateTableArray!=null){
				c.costRateTableArray=new CostRateTable[costRateTableArray.length];
				for (int i=0;i<costRateTableArray.length;i++){
					c.costRateTableArray[i]=(costRateTableArray[i]==null)?null:(CostRateTable)costRateTableArray[i].clone();
					if (c.costRateTableArray[i]!=null) {
						c.costRateTableArray[i].initAfterCloning();
						c.costRateTableArray[i].bindOwner(null);
					}
				}
			}
			return c;
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}

	
	public void setCostRateTable(int index, CostRateTable t) {
		if (t != null) { t.setRateContext(materialResource, costResource); t.bindOwner(owner); }
		costRateTableArray[index] = t;
	}
	public void setCostRateTable(CostRateIndex.Kind index, CostRateTable table) {
		setCostRateTable(java.util.Objects.requireNonNull(index, "index").code(), table);
	}
	
	private CostRate getCurrent() {
		return (CostRate)costRateTableArray[CostRateIndex.Kind.A.code()].findCurrent();
	}
	public double getCostPerUse() {
		return getCurrent().getCostPerUse();
	}

	public Rate getOvertimeRate() {
		return getCurrent().getOvertimeRate();
	}

	public Rate getStandardRate() {
		return getCurrent().getStandardRate();
	}



	public void setCostPerUse(double costPerUse) {
		getCurrent().setCostPerUse(costPerUse);		
	}



	public void setOvertimeRate(Rate overtimeRate) {
		getCurrent().setOvertimeRate(overtimeRate);		
	}



	public void setStandardRate(Rate standardRate) {
		getCurrent().setStandardRate(standardRate);
	}
	
	
	/**
	 * 
	 * 
	 */
	public CostRateTables() { this(null); }

	public CostRateTables(com.microproject.model.resource.EnterpriseResource owner) {
		super();
		this.owner = owner;
		costRateTableArray = new CostRateTable[Settings.NUM_COST_RATES]; // initialize array
		costRateTableArray[DEFAULT] = new CostRateTable(getName(DEFAULT)); //add default element
		costRateTableArray[DEFAULT].bindOwner(owner);
	}
	public long getEffectiveDate() {
		return getCurrent().getEffectiveDate();
	}
	public void setEffectiveDate(long effectiveDate) throws InvalidValueObjectForIntervalException {
		getCurrent().setEffectiveDate(effectiveDate);
	}
	public boolean isReadOnlyEffectiveDate(FieldContext fieldContext) {
		return getCurrent().isReadOnlyEffectiveDate(fieldContext);
	}
	
	public void serialize(ObjectOutputStream s) throws IOException {
	    s.writeObject(names);
	    
	    ArrayList[] costRates=new ArrayList[costRateTableArray.length];
	    for (int i=0;i<costRates.length;i++){
	    	costRates[i]=(costRateTableArray[i]==null)?null:costRateTableArray[i].getValueObjects();
	    }
	    s.writeObject(costRates);
	}
	
	public static CostRateTables deserialize(ObjectInputStream s) throws IOException, ClassNotFoundException  {
		CostRateTables t=new CostRateTables();
		t.names=(String[])s.readObject();
		ArrayList[] costRates=(ArrayList[])s.readObject();
		t.costRateTableArray=new CostRateTable[costRates.length];
	    for (int i=0;i<costRates.length;i++){
	    	t.costRateTableArray[i]=(costRates[i]==null)?null:new CostRateTable(t.names[i],costRates[i]);
	    }
		return t;
	}
	@Override public boolean isReadOnlyOvertimeRate(FieldContext fieldContext) {
		return getCurrent().isReadOnlyOvertimeRate(fieldContext);
	}

	public boolean fieldHideOvertimeRate(FieldContext fieldContext) {
		return getCurrent().fieldHideOvertimeRate(fieldContext);
	}


}
