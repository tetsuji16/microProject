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
import java.util.ArrayList;

import com.microproject.datatype.TimeUnit;

import com.microproject.node.model.NodeModel;
import com.microproject.interval.ValueObjectForInterval;
import com.microproject.interval.ValueObjectForIntervalTable;
import com.microproject.undo.DataFactoryUndoController;

public class CostRateTable extends ValueObjectForIntervalTable{
	static final long serialVersionUID = 555455555229L;
	private transient boolean materialResource;
	private transient boolean costResource;
	private transient com.microproject.model.resource.EnterpriseResource owner;

	void bindOwner(com.microproject.model.resource.EnterpriseResource owner) { this.owner = owner; }
	com.microproject.model.resource.EnterpriseResource owner() { return owner; }

	boolean isMaterialResource() {
		return materialResource;
	}

	boolean isFixedCostResource() { return materialResource || costResource; }

	void setRateContext(boolean materialResource, boolean costResource) {
		boolean wasFixed = isFixedCostResource();
		this.materialResource = materialResource;
		this.costResource = costResource;
		// POD reconstructs the table wrapper around deserialized entries.
		if (isFixedCostResource()) initAfterCloning();
		if (isFixedCostResource() || wasFixed) {
			int unit = isFixedCostResource() ? TimeUnit.NON_TEMPORAL : TimeUnit.HOURS;
			for (ValueObjectForInterval row : getList()) ((CostRate) row).useZeroRateUnit(unit);
		}
	}
	public CostRateTable(String name) {
		super(name);
	}
	public CostRateTable() {
		super();
	}
	public CostRateTable(String name, ArrayList valueObjects) { //serialization
		super(name,valueObjects);
	}
	
	public String getCategory() {
		return "costRate";
	}
	protected ValueObjectForInterval createValueObject(long date) {
		CostRate row = new CostRate(this, date);
		if (isFixedCostResource()) row.useZeroRateUnit(TimeUnit.NON_TEMPORAL);
		return row;
	}

	
	
	public static CostRateTable deserialize(ObjectInputStream s) throws IOException, ClassNotFoundException  {
		return (CostRateTable)deserialize(s,new CostRateTable());
	}

	protected boolean isGroupDirty=false;
	public final boolean isGroupDirty() {
		return isGroupDirty;
	}
	public final void setGroupDirty(boolean isGroupDirty) {
		this.isGroupDirty = isGroupDirty;
	}
	
	//Undo
	protected transient DataFactoryUndoController undoController;
	protected void initUndo(){
		undoController=new DataFactoryUndoController(this);
	}
	public DataFactoryUndoController getUndoController() {
		return undoController;
	}
	
	public void initOutline(NodeModel nodeModel){}

	public boolean containsAssignments(){return false;}

	
}

