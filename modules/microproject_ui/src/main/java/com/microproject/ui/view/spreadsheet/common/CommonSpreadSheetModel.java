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
package com.microproject.ui.view.spreadsheet.common;
import java.util.function.Function;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

import javax.swing.table.AbstractTableModel;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.AbstractLayoutCache;
import javax.swing.tree.TreePath;

import org.netbeans.swing.outline.DefaultOutlineModel;
import org.netbeans.swing.outline.OutlineModel;
import org.netbeans.swing.outline.RowModel;
import org.netbeans.swing.outline.TreePathSupport;


import com.microproject.ui.view.model.cache.CacheInterval;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.event.CacheEvent;
import com.microproject.ui.view.model.event.CacheListener;
import com.microproject.ui.view.model.event.CompositeCacheEvent;
import com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.view.configuration.CellFormat;
import com.microproject.view.configuration.CellStyle;
import com.microproject.node.Node;
import com.microproject.model.assignment.Assignment;
/**
 *  
 */
@SuppressWarnings("unchecked")
public abstract class CommonSpreadSheetModel extends AbstractTableModel implements CacheListener, OutlineModel, RowModel {
	private static final long serialVersionUID = -8141406757662094298L;

	protected NodeModelCache cache = null;
	protected FieldContext fieldContext = null; // only used if a field context is set
	protected CellStyle cellStyle;
	private final ActionList actionList;
	protected SpreadSheetColumnModel colModel;
	private transient OutlineModel outlineDelegate;

	
	/**
	 *  
	 */
	public CommonSpreadSheetModel(NodeModelCache cache,SpreadSheetColumnModel colModel, CellStyle cellStyle, Function<Object, String> actionList) {
		super();
		this.colModel = colModel;
		this.cellStyle=cellStyle;
		this.actionList = new ActionList(actionList);
		setCache(cache);
	}
	
	protected CacheListener cacheListener=null;
	public void setCache(NodeModelCache cache){
		if (cache==this.cache) return;
		if (this.cache!=null) 
			this.cache.removeNodeModelListener(this);
		this.cache = cache;
		cache.addNodeModelListener(this);
		fireTableDataChanged();

	}
    public void graphicNodesCompositeEvent(CompositeCacheEvent compositeEvent){
        // The tables showing this model keep their selection across the whole update, not interval by interval.
        ArrayList<Runnable> finishers = new ArrayList<>();
        try {
            for (javax.swing.event.TableModelListener listener : getTableModelListeners())
                if (listener instanceof CommonSpreadSheet sheet)
                    finishers.add(sheet.beginProjectionUpdate());
            for (Iterator<?> iterator = compositeEvent.getNodeEvents().iterator(); iterator.hasNext();){
                CacheEvent event = (CacheEvent) iterator.next();
                ArrayList<CacheInterval> intervals = new ArrayList<>(event.getIntervalCount());
                event.forIntervals(obj -> intervals.add((CacheInterval) obj));
                fireIntervalEvents(event.getType(), intervals);
            }
        } finally {
            runAll(finishers.iterator());
        }
    }

    /** Runs every step even when one fails, so that no table is left waiting for the end of the update. */
    private static void runAll(Iterator<Runnable> steps) {
        if (!steps.hasNext()) return;
        try {
            steps.next().run();
        } finally {
            runAll(steps);
        }
    }

    /**
     * Fires one table event per merged interval.  A removal's intervals are row numbers
     * of the list before the removal, so they are fired from the bottom up: each
     * deletion then leaves the rows of the intervals above it where they were.  Fired
     * top-down, a later interval would name rows that have already moved up, and a
     * listener that keeps per-row state (the row header's row heights) would delete
     * the wrong rows or read past its end (#2736).
     */
    static void fireIntervalEvents(int type, List<CacheInterval> intervals, IntervalSink sink) {
        if (intervals == null || intervals.isEmpty()) {
            return;
        }
        List<CacheInterval> sorted = new ArrayList<>(intervals);
        sorted.sort(Comparator.comparingInt(CacheInterval::getStart).thenComparingInt(CacheInterval::getEnd));

        List<int[]> merged = new ArrayList<>();
        for (CacheInterval interval : sorted) {
            int[] last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            if (last != null && interval.getStart() <= last[1] + 1) {
                last[1] = Math.max(last[1], interval.getEnd());
            } else {
                merged.add(new int[] { interval.getStart(), interval.getEnd() });
            }
        }
        if (type == CacheEvent.NODES_REMOVED) {
            java.util.Collections.reverse(merged);
        }
        for (int[] range : merged) {
            sink.fire(type, range[0], range[1]);
        }
    }

    /** Receives each merged interval of a cache event. */
    @FunctionalInterface
    interface IntervalSink {
        void fire(int type, int start, int end);
    }

    private void fireIntervalEvents(int type, List<CacheInterval> intervals) {
        fireIntervalEvents(type, intervals, this::fireIntervalEvent);
    }

    private void fireIntervalEvent(int type, int start, int end) {
        switch (type) {
            case CacheEvent.NODES_CHANGED -> fireTableRowsUpdated(start, end);
            case CacheEvent.NODES_INSERTED -> fireTableRowsInserted(start, end);
            case CacheEvent.NODES_REMOVED -> fireTableRowsDeleted(start, end);
            default -> {
            }
        }
    }
	
	public ArrayList<Field> getFieldArray() {
		return colModel.getFieldArray();
	}
	public void setFieldArray(ArrayList<Field> fieldArray) {
		colModel.setFieldArray(fieldArray);
	}

	public NodeModelCache getCache() {
		return cache;
	}

	public abstract Field getFieldInColumn(int col);
	public abstract boolean isCellEditable(int row, int col);

	@Override
	public Object getValueFor(Object node, int column) {
		if (!(node instanceof GraphicNode graphicNode))
			return null;
		int row = cache.getRowAt(graphicNode);
		return row >= 0 ? getValueAt(row, column) : null;
	}

	@Override
	public void setValueFor(Object node, int column, Object value) {
		if (!(node instanceof GraphicNode graphicNode))
			return;
		int row = cache.getRowAt(graphicNode);
		if (row >= 0)
			setValueAt(value, row, column);
	}

	@Override
	public boolean isCellEditable(Object node, int column) {
		if (!(node instanceof GraphicNode graphicNode))
			return false;
		int row = cache.getRowAt(graphicNode);
		return row >= 0 && isCellEditable(row, column);
	}

	@Override
	public Object getRoot() { return getCache().getRoot(); }

	@Override
	public Object getChild(Object parent, int index) { return getCache().getChild(parent, index); }

	@Override
	public int getChildCount(Object parent) { return getCache().getChildCount(parent); }

	@Override
	public boolean isLeaf(Object node) { return getCache().isLeaf(node); }

	@Override
	public int getIndexOfChild(Object parent, Object child) { return getCache().getIndexOfChild(parent, child); }

	@Override
	public void valueForPathChanged(TreePath path, Object newValue) { }

	@Override
	public void addTreeModelListener(TreeModelListener listener) { getCache().addTreeModelListener(listener); }

	@Override
	public void removeTreeModelListener(TreeModelListener listener) { getCache().removeTreeModelListener(listener); }

	@Override
	public TreePathSupport getTreePathSupport() {
		ensureOutlineDelegate();
		return outlineDelegate.getTreePathSupport();
	}

	@Override
	public boolean isLargeModel() { return false; }

	@Override
	public AbstractLayoutCache getLayout() {
		ensureOutlineDelegate();
		return outlineDelegate.getLayout();
	}

	private void ensureOutlineDelegate() {
		if (outlineDelegate == null && getCache() != null)
			outlineDelegate = DefaultOutlineModel.createOutlineModel(getCache(), this, false, "");
	}

	public String getColumnName(int col) {
		return ""+col;
	}

	
	public int getRowMultiple(){ //for TimeSpreadSheet
		return 1;
	}
	
	//real rows
	public int getRowCount() {
		return getCache().getSize()*getRowMultiple();
	}
	
	public GraphicNode getNode(int row) {
		return getNodeFromCacheRow(row);
	}

	public void changeCollapsedState(int row) {
		getCache().changeCollapsedState((GraphicNode)getCache().getElementAt(row));
	}
	
	
	
	public CellFormat getCellProperties(GraphicNode node){
		return cellStyle.getCellFormat(node);
	}
	
	private String[] actions=null;
	public String[] getActionList(){
		if (actions==null){
			actions=actionList.commands(getCache().getModel());
		}
		return actions;
	}
	public void clearActions(){
		actions=null;
	}
	public static String[] convertActions(String actionList) {
		return ActionList.parse(actionList);
	}
	
	
	protected Node getNodeInRow(int row) {
		return SpreadSheetUtils.getNodeInRow(row,getRowMultiple(),cache);
		
	}
	public LinkedList<Node> getPreviousVisibleNodesFromRow(int row) {
		LinkedList<Node> siblings = null;
		for (int r=row-1;r>=0;r--){
			Node node=getNodeInRow(r);
			if (node.getImpl() instanceof Assignment) continue;
			if (siblings == null) siblings = new LinkedList<>();
			siblings.addFirst(node);
			if (!node.isVoid()) return siblings;
		}
		return null; //no need to move nodes in this case since they are children of root
	}
	protected Node getNextNonVoidSiblingFromRow(int row) {
		int rowCount=getRowCount();
		Node ref=getNodeInRow(row);
		Object parent=ref.getParent();
		for (int r=row+1;r<rowCount;r++){
			Node node=getNodeInRow(r);
			if (node.getImpl() instanceof Assignment) continue;
			if (node.getParent()!=parent) break;
			if (!node.isVoid()) return node;
		}
		return null;
	}

	private GraphicNode getNodeFromCacheRow(int row) {
		return SpreadSheetUtils.getNodeFromCacheRow(row,getRowMultiple(),cache);
	}
	

	protected int findNodeRow(Node node, int searchEnd) { // limit endpoint because parents are always above 
		for (int i = 0; i < searchEnd; i++) {
			if (getNodeInRow(i) == node)
				return i;
		}
		return -1;
	}

	public int findGraphicNodeRow(Object node) {
		int row=getCache().getRowAt(node);
		if (row==-1) return -1;
		return row*getRowMultiple();
	}
	
	public Object getObjectInRow(int row) {
		if (row == -1)
			return null;
		GraphicNode gnode = getNodeFromCacheRow(row);
		if (gnode == null)
			return null;
		return gnode.getNode().getImpl();
	
	}
	int findObjectRow(Object object) {
		for (int i = 0; i < getRowCount(); i++) {
			if (getObjectInRow(i) == object)
				return i;
		}
		return -1;
	}

	
	
	
	
	
	public abstract int getColumnCount();
	public abstract Object getValueAt(int rowIndex, int columnIndex);
	
	/**
	 * @see javax.swing.table.TableModel#getColumnClass(int)
	 */
	public Class<?> getColumnClass(int col) {
		return getFieldInColumn(col).getDisplayType(); 
	}
	
	
	public void fireUpdateAll(){
		fireTableDataChanged();
	}
	
/**
 * Finds the node for this object
 * @param object
 * @return Node found, null if not found
 

	/**
	 * @param fieldContext The fieldContext to set.
	 */
	public void setFieldContext(FieldContext fieldContext) {
		this.fieldContext = fieldContext;
	}
	public FieldContext getFieldContext() {
		return fieldContext;
	}
	public boolean isRowEditable(int row) {
		return true;
	}

}
