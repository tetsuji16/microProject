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
package com.microproject.node.summaries;


import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.node.Node;
import com.microproject.node.NodeVisitor;

/**
 *
 */
public abstract class SummaryVisitor implements NodeVisitor {
	private static final java.util.Set<String> UNKNOWN_WORK_FIELDS = java.util.Set.of("Field.work", "Field.actualWork", "Field.remainingWork",
		"Field.cumulativeWork", "Field.overallocation", "Field.remainingAvailability");
	protected Field field;
	private FieldContext context = null;
	private boolean unknownAggregate;
	public SummaryVisitor() {
	}
	/*public SummaryVisitor(NodeField field) {
		this.field=field;
	}*/
	
	/**
	 * @param field The field to set.
	 */
	public void setField(Field field) {
		this.field = field;
		reset();
	}
	
	
	public void accept(Object node) {
	    Object nodeImpl=((Node)node).getImpl();
		if (field.getId() != null && UNKNOWN_WORK_FIELDS.contains(field.getId())
				&& com.microproject.model.assignment.TimeDistributedFieldVisibility.hasAggregateOwner(nodeImpl)
				&& field.isHidden(nodeImpl, context)) {
			unknownAggregate = true;
			return;
		}
		Object value = field.getValue(nodeImpl,context);
		if (value != null)
			addToSummary(value);
	}
	
	public boolean hasUnknownAggregate() { return unknownAggregate; }
	protected final void clearUnknownAggregate() { unknownAggregate = false; }
	public abstract  Object getSummary();
	
	public  abstract void addToSummary(Object value); //summary+=((Integer)value).intValue(); for extense

	public void setContext(FieldContext context) {
		this.context = context;
	}
}
