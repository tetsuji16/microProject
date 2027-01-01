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
package com.microproject.ui.view.spreadsheet.common.transfer;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.TransferHandler;

import java.util.function.Predicate;

import org.apache.commons.collections4.Transformer;

import com.microproject.field.Field;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;

/**
 *
 */
public class NodeListTransferHandler extends TransferHandler {
	private static final long serialVersionUID = 3839489819011260564L;

	    private static final Logger logger = Logger.getLogger(NodeListTransferHandler.class.getName());
	    public NodeListTransferHandler(SpreadSheet spreadSheet){
	    	super();
	    	this.spreadSheet=spreadSheet;
	    }
	    transient protected SpreadSheet spreadSheet;
	    private transient List<Node> pendingCutNodes;
	    private transient int[] pendingCutRows;
	    private transient int[] pendingCutColumns;
	    private transient boolean pendingCellCut;
	    
	    public SpreadSheet getSpreadSheet() {
			return spreadSheet;
		}
		public void setSpreadSheet(SpreadSheet spreadSheet) {
			this.spreadSheet = spreadSheet;
		}
		public void exportToClipboard(JComponent c, Clipboard clip, int action) {
	        boolean exportSuccess = false;
	        Transferable t = null;

	        if (action != NONE) {
	            t = createTransferable(c,action);
	            if (t != null) {
				try {
					clip.setContents(t, null);
					exportSuccess = true;
				} catch (IllegalStateException e) {
					logger.log(Level.FINE, "Clipboard is currently unavailable", e);
				}
	            }
	        }

	        if (exportSuccess) {
	            exportDone(c, t, action);
	        } else {
	            exportDone(c, null, NONE);
	        }
	    }
		private boolean transformSubprojectBranches(Node parent,NodeModelDataFactory dataFactory,Predicate<Object> p){
			if (dataFactory instanceof Project &&
					parent.getImpl() instanceof SubProj
//					&&!((Project)dataFactory).getSubprojectHandler().canInsertProject( ((SubProj)parent.getImpl()).getSubprojectUniqueId() )
			){
				if (!p.test(parent)) return false;
				
			}
			for (Enumeration<?> e=parent.children();e.hasMoreElements();){
					Node node=(Node)e.nextElement();
					if (!transformSubprojectBranches(node,dataFactory,p)) return false;

			}
			return true;
		}
		
	protected Transferable createTransferable(JComponent c, int action) {
		SpreadSheet spreadSheet=getSpreadSheet(c);
		if (spreadSheet==null) return null;
		if (action == TransferHandler.MOVE && spreadSheet.refuseRetiredPoolMutation()) return null;
		spreadSheet.finishCurrentOperations();
		ArrayList<Node> nodes = new ArrayList<>(spreadSheet.getSelectedNodes());

		ArrayList<Field> fields = copyFields(spreadSheet.getSelectedFields());
		boolean nodeSelection=(fields==null);
		if (fields==null) fields=copyFields(spreadSheet.getSelectableFields());
		// The row highlight around an active cell is a navigation affordance, not a request to
		// copy every field in that row.  A row-header selection remains the explicit way to
		// copy complete task rows (and therefore keeps its node flavor).
		CommonSpreadSheet.CellBlock block=spreadSheet.cellCommandBlock();
		int[] rows=block.rows();
		int[] columns=block.columns();
		if (!nodeSelection && columns.length!=spreadSheet.getSelectedColumnCount()) {
			Field activeField = ((SpreadSheetModel)spreadSheet.getModel()).getFieldInViewColumn(columns[0]);
			if (activeField != null) {
				fields = new ArrayList<Field>();
				fields.add(activeField);
			}
		}
		if (action==TransferHandler.MOVE && nodeSelection) {
			String refusal = dropRowsThatCannotBeCut(nodes, spreadSheet.getCache().getModel().getDataFactory());
			if (refusal != null) {
				Alert.error(refusal);
				if (nodes.isEmpty()) return null;
			}
		}
		NodeListTransferable transferable = new NodeListTransferable(nodes,fields,spreadSheet,
			rows,columns,nodeSelection,action==TransferHandler.MOVE);
		pendingCutNodes=null;
		pendingCutRows=null;
		pendingCutColumns=null;
		pendingCellCut=false;
		if (action==TransferHandler.COPY) return transferable;
		if (action!=TransferHandler.MOVE) return null;
		if (nodeSelection){
			for (Node node:nodes) {
				final boolean[] okForAll=new boolean[]{false};
				if (!transformSubprojectBranches(node,spreadSheet.getCache().getModel().getDataFactory(),new Predicate<>(){
					public boolean test(Object arg0) {
						if (okForAll[0]) return true;
						boolean r=Alert.okCancel(Messages.getString("Message.subprojectCut"));
						if (r) okForAll[0]=true;
						return r;
					}
				})) return null;
			}
			pendingCutNodes=nodes;
		}else{
			pendingCutRows=rows;
			pendingCutColumns=columns;
			pendingCellCut=true;
		}
		return transferable;
	}

	/**
	 * A cut copies a row and then removes it. A row its table refuses to remove
	 * (the first interval of an availability or cost-rate table) stays, so it is
	 * not copied either: a refused cut leaves the clipboard as it was (#997).
	 *
	 * @return the refusal message of a dropped row, or null when every row can be cut
	 */
	public static String dropRowsThatCannotBeCut(List<Node> nodes, NodeModelDataFactory factory) {
		if (factory == null) return null;
		String refusal = null;
		for (Iterator<Node> i = nodes.iterator(); i.hasNext();) {
			Node node = i.next();
			if (node.isVoid()) continue;
			String reason = factory.removalRefusal(node.getImpl());
			if (reason != null) {
				refusal = reason;
				i.remove();
			}
		}
		return refusal;
	}

	protected void exportDone(JComponent source, Transferable data, int action) {
		try {
			if (data==null||action!=TransferHandler.MOVE) return;
			if (spreadSheet.refuseRetiredPoolMutation()) return;
			if (pendingCellCut){
				spreadSheet.cutSelectedCellValues(pendingCutRows,pendingCutColumns);
			}else if (pendingCutNodes!=null){
				spreadSheet.commitTaskCut(pendingCutNodes);
			}
		}finally{
			pendingCutNodes=null;
			pendingCutRows=null;
			pendingCutColumns=null;
			pendingCellCut=false;
		}
	}
	    public boolean importData(JComponent c, Transferable t) {
		return importData(c, t, false);
	    }

	    public boolean importData(JComponent c, Transferable t, boolean pasteInsert) {
	    	SpreadSheet spreadSheet=getSpreadSheet(c);
		if (spreadSheet==null || spreadSheet.refuseRetiredPoolMutation()) return false;
		DataFlavor[] flavors=t.getTransferDataFlavors();
		// Preserve app-to-app row precedence and leave Paste Values, insert paste and other sheets untouched.
		// Refuse before finishing an in-progress cell edit or mutating any row.
		var html = pasteInsert ? null : TaskListClipboard.htmlFlavor(flavors);
		if (html != null && isEmptyTaskNameTarget(spreadSheet) && !hasTaskRows(t)) {
			var content = TaskListClipboard.read(t, html);
			if (content != TaskListClipboard.Plain.INSTANCE) {
				String key = content instanceof TaskListClipboard.Outline
					? "Message.taskOutlineDurationUnavailable" : "Message.taskOutlineUnsupported";
				spreadSheet.setPasteRefusal(new IllegalArgumentException(Messages.getString(key)));
				return false;
			}
		}
		spreadSheet.finishCurrentOperations();
		DataFlavor flavor=getFlavor(flavors);
	        if (flavor!=null) {
	            try {
	            	NodeModel model=((CommonSpreadSheetModel)spreadSheet.getModel()).getCache().getModel();
	            	Object data=t.getTransferData(flavor);
				if (NodeListTransferable.isNodeListFlavor(flavor) && !isNodeList(data)) {
					// Someone else's Vector: use its text, as if the rows flavor were absent.
					flavor=getTextFlavor(flavors);
					if (flavor==null) return false;
					if (pasteInsert) return spreadSheet.pasteInsertedClipboardText(t);
					data=t.getTransferData(flavor);
				}
				if (data instanceof Reader reader){
					StringWriter writer=new StringWriter();
					reader.transferTo(writer);
					data=writer.toString();
				}
	        		if (data==null) return false;
					List<Node> nodes=null;
	        		if (data instanceof List<?>){
	        			nodes=new ArrayList<>((List<Node>)data);
	        			
	        	    	for (Iterator<Node> i=nodes.iterator();i.hasNext();) {
	        	    		Node node=i.next();
					transformSubprojectBranches(node,model.getDataFactory(),new Predicate<>(){
								public boolean test(Object arg0) {
									Node parent=(Node)arg0;
									//change implementation
									NormalTask task=new NormalTask();
									Task source=((Task)parent.getImpl());
									source.cloneTo(task);
									parent.setImpl(task);
									return true;
								}	 
							});
	        			}

					if (data instanceof NodeListTransferable.TaskRows rows
						&& model.getDataFactory() instanceof Project destination
						&& rows.source != destination && !isolateTaskCalendars(nodes, destination)) return false;

					return spreadSheet.pasteNodesFromClipboard(nodes, pasteInsert);
	        		}else if (data instanceof String){
					if (!spreadSheet.prepareCellPaste()) return false;
					return NodeListTransferable.pasteString((String)data, spreadSheet);
	        		}else return false;
	            } catch (UnsupportedFlavorException | IOException e) {
	                logger.log(Level.FINE, "Failed to import spreadsheet clipboard data", e);
	                return false;
	            }
	        }
	        return false;
	    }
	    
	private static boolean isEmptyTaskNameTarget(SpreadSheet sheet) {
		if (!com.microproject.view.configuration.SpreadSheetCategories.taskSpreadsheetCategory.equals(sheet.getSpreadSheetCategory())
				|| sheet.getSelectedRow() != 0 || sheet.getSelectedRowCount() != 1 || sheet.getSelectedColumnCount() != 1
				|| !(sheet.getModel() instanceof SpreadSheetModel model) || model.getCache() == null || model.getCache().getModel() == null) return false;
		var field = model.getFieldInViewColumn(sheet.getSelectedColumn());
		return field != null && "Field.name".equals(field.getId())
			&& model.getCache().getModel().getDataFactory() instanceof Project owner && owner.getTasks().isEmpty();
	}

	private static boolean isolateTaskCalendars(List<Node> roots, Project destination) {
		Map<NormalTask, WorkingCalendar> changed = new IdentityHashMap<>();
		List<Node> pending = new ArrayList<>(roots);
		while (!pending.isEmpty()) {
			Node node = pending.remove(pending.size() - 1);
			for (Enumeration<?> children = node.children(); children.hasMoreElements();)
				pending.add((Node) children.nextElement());
			if (node.getImpl() instanceof NormalTask task && task.getTaskCalendar() != null) {
				if (!(task.getTaskCalendar() instanceof WorkingCalendar calendar)) return false;
				changed.put(task, calendar);
			}
		}
		Map<WorkingCalendar, WorkingCalendar> definitions;
		try {
			definitions = WorkingCalendar.copyTaskCalendarDefinitions(changed.values(), destination);
		} catch (IllegalArgumentException unsupported) {
			logger.log(Level.FINE, "Cannot copy task calendar definitions", unsupported);
			return false;
		}
		changed.forEach((task, calendar) -> task.setWorkCalendar(definitions.get(calendar)));
		return true;
	}

	    protected SpreadSheet getSpreadSheet(JComponent c){
			if (c instanceof SpreadSheet){
	    		return (SpreadSheet)c;
			}else return null;
	    }

	    private static ArrayList<Field> copyFields(List<Field> source) {
	    	if (source == null) {
	    		return null;
	    	}
			return new ArrayList<>(source);
	    }

	    /** Internal task rows win wherever they are advertised; otherwise the first supported text flavor. */
	    protected DataFlavor getFlavor(DataFlavor[] flavors) {
			for (DataFlavor flavor:flavors){
				if (NodeListTransferable.isNodeListFlavor(flavor)) return flavor;
			}
	        return getTextFlavor(flavors);
	    }

	    private static DataFlavor getTextFlavor(DataFlavor[] flavors) {
			for (DataFlavor flavor:flavors){
				if (DataFlavor.stringFlavor.equals(flavor)
						|| DataFlavor.getTextPlainUnicodeFlavor().equals(flavor))
					return flavor;
			}
	        return null;
	    }

	    /** True when the transferable carries internal rows, not merely their flavor. */
	    public static boolean hasTaskRows(Transferable t) {
			for (DataFlavor flavor:t.getTransferDataFlavors()){
				if (!NodeListTransferable.isNodeListFlavor(flavor)) continue;
				try {
					return isNodeList(t.getTransferData(flavor));
				} catch (UnsupportedFlavorException | IOException e) {
					logger.log(Level.FINE, "Failed to read spreadsheet clipboard rows", e);
					return false;
				}
			}
			return false;
	    }

	    private static boolean isNodeList(Object data) {
			return data instanceof List<?> list && list.stream().allMatch(Node.class::isInstance);
	    }

	    public boolean canImport(JComponent c, DataFlavor[] flavors) {
	        return getFlavor(flavors)!=null;
	    }
	    
	    public static void registerWith(SpreadSheet spreadSheet){
	    	NodeListTransferHandler handler=new NodeListTransferHandler(spreadSheet);
			spreadSheet.setTransferHandler(handler);
	    }
	    
	    
	    protected transient NodeListTransfertAction nodeListCutAction, nodeListCopyAction,nodeListPasteAction;
	    
	    protected void initCutAction(SpreadSheet.SpreadSheetAction a) {
	    	nodeListCutAction=new NodeListTransfertAction(getCutAction(),a,spreadSheet);
	    	nodeListCutAction.putValue("Name",Messages.getString("Spreadsheet.Action.cut"));
	    }
	    protected void initCopyAction(SpreadSheet.SpreadSheetAction a) {
	    	nodeListCopyAction=new NodeListTransfertAction(getCopyAction(),a,spreadSheet);
	    	nodeListCopyAction.putValue("Name",Messages.getString("Spreadsheet.Action.copy"));
	    }
	    protected void initPasteAction(SpreadSheet.SpreadSheetAction a) {
	    	nodeListPasteAction=new NodeListTransfertAction(getPasteAction(),a,spreadSheet);
	    	nodeListPasteAction.putValue("Name",Messages.getString("Spreadsheet.Action.paste"));
	    }
		public NodeListTransfertAction getNodeListCopyAction() {
			if (nodeListCopyAction==null) initCopyAction(spreadSheet.getCopyAction());
			return nodeListCopyAction;
		}
		public NodeListTransfertAction getNodeListCutAction() {
			if (nodeListCutAction==null) initCutAction(spreadSheet.getCutAction());
			return nodeListCutAction;
		}
		public NodeListTransfertAction getNodeListPasteAction() {
			if (nodeListPasteAction==null) initPasteAction(spreadSheet.getPasteAction());
			return nodeListPasteAction;
		}
	    

	    
	}
