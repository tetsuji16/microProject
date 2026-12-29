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
package com.microproject.ui.dialog.assignment;

import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

import org.apache.commons.collections4.Transformer;

import com.microproject.configuration.SpreadsheetCategoryIds;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.editor.RateEditor;
import com.microproject.ui.view.spreadsheet.renderer.RateRenderer;
import com.microproject.datatype.Rate;
import com.microproject.field.Field;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.node.Node;
import com.microproject.node.NodeList;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.event.HierarchyListener;
import com.microproject.node.hierarchy.NodeHierarchy;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelFactory;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentEntry;
import com.microproject.model.assignment.HasAssignments;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

/**
 *
 */
@SuppressWarnings("unchecked")
public class AssignmentEntryPane extends JScrollPane implements HierarchyListener {
	private static final long serialVersionUID = 1L;
	CommonAssignmentDialog dialog;
	AssignmentSpreadSheet spreadSheet;
	NodeModel assignmentModel;
	Project project;
	ResourceAssigner resourceAssigner;
	List<NormalTask> taskList = new ArrayList<>(); // empty selection to start
	public static final String spreadsheetCategory=SpreadsheetCategoryIds.ASSIGNMENT_ENTRY;
	protected NodeModelCache cache;
	private final boolean replace;
	private NodeHierarchy replacementHierarchy;
	private boolean replacementClosed;
	
	private static final int REQUEST_DEMAND_TYPE_COLUMN = 0; // hidden now
	private static final int UNITS_COLUMN = REQUEST_DEMAND_TYPE_COLUMN+1;
	private static final int COST_AMOUNT_COLUMN = UNITS_COLUMN+1;
	
	private static final class CostAmountEditor extends javax.swing.DefaultCellEditor {
		private static final long serialVersionUID = 1L;
		private final java.text.NumberFormat format = java.text.NumberFormat.getNumberInstance();

		CostAmountEditor() {
			super(new javax.swing.JTextField());
			format.setGroupingUsed(false);
			format.setMaximumFractionDigits(340);
			((javax.swing.JTextField) getComponent()).setHorizontalAlignment(JLabel.RIGHT);
		}

		@Override
		public Component getTableCellEditorComponent(javax.swing.JTable table, Object value, boolean selected,
				int row, int column) {
			return super.getTableCellEditorComponent(table, value instanceof Number ? format.format(value) : "",
				selected, row, column);
		}

		@Override
		public Object getCellEditorValue() {
			String input = com.microproject.util.FullWidthInput.normalize(super.getCellEditorValue().toString()).strip();
			var position = new java.text.ParsePosition(0);
			Number amount = format.parse(input, position);
			return amount != null && position.getIndex() == input.length() && Double.isFinite(amount.doubleValue())
				&& amount.doubleValue() >= 0 ? amount.doubleValue() : null;
		}

		@Override
		public boolean stopCellEditing() {
			if (getCellEditorValue() == null) {
				java.awt.Toolkit.getDefaultToolkit().beep();
				return false;
			}
			return super.stopCellEditing();
		}
	}

	class AssignmentSpreadSheet extends DialogEntrySpreadSheet {
		private static final long serialVersionUID = 1L;
		ResourceAssigner resourceAssigner;
		/**
		 * @param resourceAssigner
		 */
		public AssignmentSpreadSheet(ResourceAssigner resourceAssigner) {
			super(dialog);
			this.resourceAssigner = resourceAssigner;
	    	setCanModifyColumns(false);
	    	setCanSelectFieldArray(false);

		}

		private AssignmentEntry getEntryInRow(int row) {
			Node node = ((SpreadSheetModel)getModel()).getNode(row).getNode();
			if (node != null && !node.isVirtual()) 
				return (AssignmentEntry)node.getImpl();
			else
				return null;
		}
			
		public void setValueAt(Object aValue, int row, int column) {
			AssignmentEntry entry = getEntryInRow(row);
			if (entry == null)
				return;
			Field field = ((SpreadSheetModel)getModel()).getFieldInColumn(column+1);
			if (field == AssignmentEntry.getCostAmountField() && !entry.isAssigned() && resourceAssigner != null) {
				double amount = ((Number)aValue).doubleValue();
				entry.assignCostAmount(amount, units -> resourceAssigner.assign((Resource)entry.getResource(), units));
				return;
			}
			
			if (!entry.isAssigned()) { // assign it first, then set value
				if (resourceAssigner != null) {
					double units = 1.0;
					if (field == AssignmentEntry.getRateField()) {
						units = ((Rate)aValue).getValue();
					}
					resourceAssigner.assign((Resource)entry.getResource(), units);
				}
			}
			super.setValueAt(aValue,row,column);
		}
        
/**
 * Gets selected resources on spreadsheet.
 * @param assignedOnly - if true, only selected resources are returned
 * @return
 */	 	List<Resource> getSelectedResources(boolean assignedOnly){
	 		List<?> list = NodeList.nodeListToImplList(getSelectedNodes());
			ArrayList<Resource> resourceList = new ArrayList<>(assignedOnly ? 0 : list.size());
			for (Object item : list) {
				AssignmentEntry entry = (AssignmentEntry)item;
				if (!assignedOnly || entry.isAssigned()) // see if should add.
					resourceList.add((Resource) entry.getResource());
			}
			return resourceList;
	 	}
 		public TableCellEditor getCellEditor(int row, int column) {
 			TableCellEditor editor = null;
			AssignmentEntry entry = getEntryInRow(row);
			
			if (entry != null) {
				Field field = ((SpreadSheetModel)getModel()).getFieldInColumn(column+1);
				if (field == AssignmentEntry.getCostAmountField()) {
					return new CostAmountEditor();
				}
				if (field == AssignmentEntry.getRateField()) {
					if (entry.getTimeUnitLabel() != null) {
						boolean labor = (entry).getResource().isLabor();
						editor = new RateEditor(entry.getTimeUnitLabel(),field.isMoney(),labor && field.isPercent(),labor);
					}
				}
			}
			if (editor == null)
				editor =  super.getCellEditor(row, column);
			return editor;
		}
 		
		public TableCellRenderer getCellRenderer(int row, int column) {
			TableCellRenderer renderer = null;
			AssignmentEntry entry = getEntryInRow(row);
			
			if (entry != null) {
				Field field = ((SpreadSheetModel)getModel()).getFieldInColumn(column+1);
				if (field == AssignmentEntry.getRateField()) {
					if (entry.getTimeUnitLabel() != null) {
						renderer = new RateRenderer();
					}
				}
			}
			if (renderer == null)
				renderer =  super.getCellRenderer(row, column);
			return renderer;
		}

 	
	 	int getSelectedCount() {
	 		return NodeList.nodeListToImplList(getSelectedNodes()).size(); // doesn't count void nodes
	 	}
		
		public Component prepareRenderer(TableCellRenderer renderer, int row,
				int column) {
			Component component =  super.prepareRenderer(renderer, row, column);
			AssignmentEntry entry = getEntryInRow(row);
			component.setForeground(ThemeColor.of(FlatUiSupport::tableForeground));
			Field field = ((SpreadSheetModel)getModel()).getFieldInColumn(column+1);
			if (entry != null && field == AssignmentEntry.getCostAmountField() && component instanceof JLabel label) {
				if (!entry.isCostResource() || !entry.isAssigned()) label.setText("");
				else if (entry.hasMixedCostAmounts()) label.setText(Field.MULTIPLE_VALUES);
				else {
					var money = com.microproject.datatype.Money.getMoneyFormatInstance();
					money.setMaximumFractionDigits(Math.max(2, money.getMaximumFractionDigits()));
					label.setText(money.format(entry.getCostAmount()));
				}
			}
			
			if (entry != null) {
				if (entry.isAssigned()) {
					if (taskList.size() == entry.getAssignmentCount()) { // if all selected tasks are assigned to this resource, show it green
							component.setBackground(ThemeColor.of(FlatUiSupport::assignmentCompleteBackground));
					} else {
							component.setBackground(ThemeColor.of(FlatUiSupport::assignmentPartialBackground));
						if (column!=0)  {
							Field displayedField = field;
							if (displayedField == Assignment.getRequestDemandTypeField() || displayedField == AssignmentEntry.getRateField()
								|| (entry.isCostResource() && displayedField == AssignmentEntry.getCostAmountField())) {
								((JLabel)component).setText(Field.MULTIPLE_VALUES);
							}
						}
					}	
				}
			}
			return component;
		}
		
		
        
		@Override
		public boolean editCellAt(int row, int col, java.util.EventObject event) {
			// The sheet finishes active edits before dispatching doDoubleClick.
			// Start this editor only there, so the initial zero is never committed.
			if (event instanceof java.awt.event.MouseEvent && !replace && col >= 0
					&& ((SpreadSheetModel)getModel()).getFieldInColumn(col + 1) == AssignmentEntry.getCostAmountField())
				return false;
			return super.editCellAt(row, col, event);
		}

		@Override
		public void doDoubleClick(int row, int col) {
			if (!replace && col >= 0 && ((SpreadSheetModel)getModel()).getFieldInColumn(col + 1)
					== AssignmentEntry.getCostAmountField()) {
				if (!isEditing() && isCellEditable(row, col)) editCellAt(row, col);
				return;
			}
                if (dialog instanceof AssignmentDialog assignmentDialog) {
                    assignmentDialog.assign();
                    assignmentDialog.setVisible(false);
                } else if (dialog instanceof ReplaceAssignmentDialog replaceAssignmentDialog)
                    replaceAssignmentDialog.onOk();
        }
}
	public class NodeFactoryTransformer implements Transformer<Object, Object>{
		public Object transform(Object impl) {
		    if (impl instanceof HasAssignments hasAssignments){
		        return new AssignmentEntry(hasAssignments, null,project);
		    }
		    return null;
		}
    }

	protected Consumer<Object> transformerClosure;
	
	public AssignmentEntryPane(CommonAssignmentDialog dialog, Project project, ResourceAssigner resourceAssigner, boolean replace,Consumer<Object> transformerClosure) {
		super();
		this.replace = replace;
		this.resourceAssigner = resourceAssigner;
		this.dialog=dialog;
		this.transformerClosure=transformerClosure;
	}
	
	private SpreadSheetFieldArray getFields() {
		return SpreadSheetFieldArray.getConfiguredFromId(spreadsheetCategory,
				replace ? "Spreadsheet.AssignmentEntry.replaceResources"
						: "Spreadsheet.AssignmentEntry.assignResources");
	}
	public void init() {
		if (project == null || replacementClosed)
			return;
		ResourcePool pool = project.getResourcePool();
		NodeHierarchy hierarchy = pool.getResourceOutline().getHierarchy();
		if (replace) {
			if (replacementHierarchy != null && replacementHierarchy != hierarchy)
				replacementHierarchy.removeHierarchyListener(this);
			replacementHierarchy = hierarchy;
		}
		hierarchy.removeHierarchyListener(this);
		hierarchy.addHierarchyListener(this);
	
			assignmentModel = NodeModelFactory.getInstance().replicate(pool.getResourceOutline(),new NodeFactoryTransformer());
			assignmentModel.getHierarchy().setNbEndVoidNodes(0); // don't allow blank lines
		if (spreadSheet==null){
			spreadSheet = new AssignmentSpreadSheet(resourceAssigner);
			spreadSheet.setSpreadSheetCategory(spreadsheetCategory);  // for columns.  Must do first
			// Keep ActionList.assignmentEntry (Copy only); overriding it with no
			// actions would hide the configured row command and its Ctrl+C route.
		}
		
		
		NodeModelCache previousCache = cache;
		try {
			cache=NodeModelCacheFactory.getInstance().createDefaultCache(assignmentModel,pool,NodeModelCache.ASSIGNMENT_TYPE,"AssignmentEntry",transformerClosure);
			SpreadSheetFieldArray fields=getFields();
			spreadSheet.setCache(cache,fields,fields.getCellStyle(),fields.getActionList());
		} finally {
			// Each one-shot replacement cache owns its reference; replacing it must release the old one.
			if (replace && previousCache != null && previousCache != cache)
				previousCache.close();
		}
		
		if (!replace) { // Keep this width aligned with the spreadsheet definition until it becomes data-driven.
			spreadSheet.getColumnModel().getColumn(UNITS_COLUMN).setPreferredWidth(50);
			spreadSheet.getColumnModel().getColumn(COST_AMOUNT_COLUMN).setPreferredWidth(100);
		}

		JViewport viewport = createViewport();
		viewport.setView(spreadSheet);
		setViewport(viewport);
		
		setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		// Populate the model before deriving the viewport size.  Otherwise a newly
		// opened assignment dialog sees a zero-row table and fixes its viewport at
		// zero height, leaving the resource list visible but impossible to select.
		updateTable();
		
		Dimension d=spreadSheet.getPreferredSize();
		Dimension enclosing=new Dimension();

		enclosing.setSize(d.getWidth()/*+rowHeaderWidth*/,d.getHeight());
		viewport.setPreferredSize(enclosing);
	}
	
	/** Permanently release only the resources owned by the one-shot replacement dialog. */
	void closeReplacement() {
		if (!replace || replacementClosed) return;
		replacementClosed = true;
		if (replacementHierarchy != null) {
			replacementHierarchy.removeHierarchyListener(this);
			replacementHierarchy = null;
		}
		try {
			if (spreadSheet != null) spreadSheet.cleanUp();
		} finally {
			if (cache != null) cache.close();
		}
	}

	/**
	 * @param project The project to set.
	 */
	public void setProject(Project project) {
		this.project = project;
		init();
	}
	
	/**
	 * Functor to call setAssignmentsFromTaskList
 */	private class AssignmentEntrySetter implements Consumer<Object> {
		List<NormalTask> taskList;
		AssignmentEntrySetter(List<NormalTask> taskList) {
			this.taskList = taskList;
		}
		

		public void accept(Object arg0) {
			AssignmentEntry entry = (AssignmentEntry)(((Node)arg0).getImpl());
			entry.setAssignmentsFromTaskList(taskList);
		}
		
	}

	void setSelectedTasks(List<NormalTask> taskList) {
  		this.taskList = taskList;
		updateTable();
		boolean enabled = !taskList.isEmpty();
		spreadSheet.setEnabled(enabled);
		spreadSheet.getRowHeader().setEnabled(enabled);

	}
 	List<Resource> getSelectedResources(boolean assignedOnly){
  		return spreadSheet.getSelectedResources(assignedOnly);
  	}

 	
 	int getSelectedCount(){
 		return spreadSheet.getSelectedCount();
 	}

 	void updateTable() {
 		assignmentModel.getHierarchy().visitAll(new AssignmentEntrySetter(taskList));
 		((SpreadSheetModel)spreadSheet.getModel()).getCache().update();
 		((SpreadSheetModel)spreadSheet.getModel()).fireTableDataChanged(); // redraw it
 	}
 	
 	
 	
 	
    public AssignmentSpreadSheet getSpreadSheet() {
        return spreadSheet;
    }

    

	public void nodesChanged(HierarchyEvent e) {
	}

	public void nodesInserted(HierarchyEvent e) {
		init();
	}

	public void nodesRemoved(HierarchyEvent e) {
		init();
	}

	public void structureChanged(HierarchyEvent e) {
	}
}
