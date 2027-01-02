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

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.tree.TreeNode;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;


import com.microproject.ui.view.spreadsheet.PasteValuesCommand;
import com.microproject.ui.view.spreadsheet.SheetCellResolver;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.field.BooleanText;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.options.EditOption;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;



/**
 *
 */
public class NodeListTransferable implements Transferable {
    private static final Logger logger = Logger.getLogger(NodeListTransferable.class.getName());
    
    public static final String NODE_LIST_MIME_TYPE=DataFlavor.javaJVMLocalObjectMimeType+";class=java.util.Vector";
    private static final DataFlavor NODE_LIST_FLAVOR = createNodeListFlavor();

    private DataFlavor[] flavors;
    private DataFlavor nodeListDataFlavor;
    private Set<DataFlavor> flavorSet;

	protected ArrayList<Node> nodeList;
	protected ArrayList<Field> fields;
	protected SpreadSheet spreadsheet;
	protected int[] rows,cols;
	protected boolean nodeSelection;
	private final String stringData;
	private final NodeModel nodeModel;
	private final boolean move;

	public NodeListTransferable(ArrayList<Node> nodeList, ArrayList<Field> fields,SpreadSheet spreadSheet,int[] rows,int[] cols, boolean nodeSelection) {
		this(nodeList, fields, spreadSheet, rows, cols, nodeSelection, false);
	}

	/** @param move true for a cut: the pasted copies keep their links to unselected tasks, a copy duplicates only links among the copied tasks */
	public NodeListTransferable(ArrayList<Node> nodeList, ArrayList<Field> fields,SpreadSheet spreadSheet,int[] rows,int[] cols, boolean nodeSelection, boolean move) {
		this.move=move;
		this.nodeSelection=nodeSelection;
		nodeModel=((CommonSpreadSheetModel)spreadSheet.getModel()).getCache().getModel();
		nodeListDataFlavor=NODE_LIST_FLAVOR;
		if (nodeSelection){
				flavors=new DataFlavor[]{
						nodeListDataFlavor,
						DataFlavor.stringFlavor,
						DataFlavor.getTextPlainUnicodeFlavor()};
			this.nodeList=new ArrayList<>(copyNodes(nodeList));
			this.fields=fields;
		}else{
			flavors=new DataFlavor[]{
					DataFlavor.stringFlavor,
					DataFlavor.getTextPlainUnicodeFlavor()};
		}
		flavorSet=new HashSet<>();
		Collections.addAll(flavorSet, flavors);
		this.spreadsheet=spreadSheet;
		this.rows=rows;
		this.cols=cols;
		stringData = nodeSelection
				? nodeListToString(nodeList, spreadSheet, fields)
				: selectionToString(spreadSheet, rows, cols);
	}

	// The native clipboard wraps Transferable. Carry the source with the local
	// Vector payload instead; the text flavors never contain document objects.
	static final class TaskRows extends java.util.Vector<Node> {
		private static final long serialVersionUID = 1L;
		final transient Project source;

		TaskRows(Project source, List<Node> rows) {
			super(rows);
			this.source = source;
		}
	}

	private List<Node> copyNodes(List<Node> nodes) {
		return move ? nodeModel.copyForMove(nodes,NodeModel.SILENT) : nodeModel.copy(nodes,NodeModel.SILENT);
	}

	public DataFlavor[] getTransferDataFlavors() {
		return flavors.clone();
	}

	public boolean isDataFlavorSupported(DataFlavor flavor) {
        for (int i = 0; i < flavors.length; i++) {
    	    if (flavor.equals(flavors[i])) {
    	        return true;
    	    }
    	}
    	return false;
	}

	public Object getTransferData(DataFlavor flavor)
			throws UnsupportedFlavorException, IOException {
		if (!flavorSet.contains(flavor)) throw new UnsupportedFlavorException(flavor);
		if (nodeListDataFlavor.equals(flavor)){
			List<Node> rows = copyNodes(nodeList);
			return nodeModel.getDataFactory() instanceof Project source ? new TaskRows(source, rows) : rows;
		}else if (DataFlavor.stringFlavor.equals(flavor))
		    return stringData;
		else if (DataFlavor.getTextPlainUnicodeFlavor().equals(flavor))
		    return new StringReader(stringData);
		else throw new UnsupportedFlavorException(flavor);
	}
	
	/** Clipboard text format: tab separated, RFC 4180 style quoting, LF record separator. */
	private static final CSVFormat CLIPBOARD_FORMAT = CSVFormat.TDF.builder()
			.setIgnoreSurroundingSpaces(false)
			.setIgnoreEmptyLines(false)
			.setRecordSeparator('\n')
			.get();

	static String formatRows(List<List<String>> rows){
		StringWriter out=new StringWriter();
		try (CSVPrinter printer=new CSVPrinter(out,CLIPBOARD_FORMAT)){
			for (List<String> row : rows)
				printer.printRecord(row);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toString();
	}

	/** Parses clipboard text; text that is not well-formed quoted TSV yields no rows. */
	static List<List<String>> parseRows(String s){
		if (s==null)
			return List.of();
		try (CSVParser parser=CLIPBOARD_FORMAT.parse(new StringReader(s))){
			List<List<String>> rows=new ArrayList<>();
			for (var record : parser)
				rows.add(record.toList());
			return rows;
		} catch (IOException | UncheckedIOException | IllegalStateException e) {
			logger.log(Level.FINE, "Clipboard text is not valid tab separated text", e);
			return List.of();
		}
	}

	public static String nodeListToString(List<Node> nodeList,SpreadSheet spreadsheet,List<Field> fields){
		List<List<String>> rows=new ArrayList<>();
		for (Node node : nodeList){
			collectNodeRows(node,rows,spreadsheet,fields);
		}
		return formatRows(rows);
	}
	private static void collectNodeRows(Node node, List<List<String>> rows, SpreadSheet spreadsheet, List<Field> fields){
		CommonSpreadSheetModel model=(CommonSpreadSheetModel)spreadsheet.getModel();
		List<String> row=new ArrayList<>(fields.size());
		for (Field field : fields){
			Object value=field.getValue(node,model.getCache().getWalkersModel(),model.getFieldContext());
			row.add(clipboardText(value, field));
		}
		rows.add(row);
		for (Iterator<TreeNode> i=node.childrenIterator();i.hasNext();)
			collectNodeRows((Node)i.next(),rows,spreadsheet,fields);
	}
	
	
	
	/** Yes/No cells copy as the text the sheet shows (Microsoft Project copies Yes/No, not true/false). */
	private static String clipboardText(Object value, Field field) {
		if (value == null)
			return "";
		if (value instanceof Boolean bool)
			return BooleanText.label(field == null ? null : field.getId(), bool);
		if (field != null && field.isPercent() && !field.isRate() && value instanceof Double)
			return com.microproject.datatype.PercentFormat.getInstance().format(value); // displayed text, e.g. 50%
		return value.toString();
	}

	public static String selectionToString(SpreadSheet spreadsheet,int[] rows, int[] cols){
		List<List<String>> table=new ArrayList<>(rows.length);
		for (int r=0;r<rows.length;r++){
			List<String> row=new ArrayList<>(cols.length);
			for (int c=0;c<cols.length;c++){
				Object value=spreadsheet.getValueAt(rows[r],cols[c]);
				String text="";
				if (value!=null&&!(value instanceof Task))
					if (value instanceof Date)
						text=EditOption.getInstance().getDateFormat().format((Date)value);
					else text=clipboardText(value, spreadsheet.getModel() instanceof SpreadSheetModel model
						? model.getFieldInViewColumn(cols[c]) : null);
				row.add(text);
			}
			table.add(row);
		}
		return formatRows(table);
	}

	/** Parses clipboard text into nodes; rows that fail to parse are reported in the result, not dropped. */
	public static PastedRows stringToNodeList(String s,SpreadSheet spreadsheet,List<Field> fields,NodeModelDataFactory factory){
		return PastedRows.parse(parseRows(s),cells->stringToNode(cells,spreadsheet,fields,factory));
	}
	/** @return the node, or null for a blank row; @throws FieldParseException if the row cannot be parsed */
	public static Node stringToNode(List<String> cells,SpreadSheet spreadsheet,List<Field> fields,NodeModelDataFactory factory) throws FieldParseException{
		String category=spreadsheet.getSpreadSheetCategory();
		if (cells.isEmpty()||cells.size()==1&&cells.get(0).isEmpty())
			return null;
		Node node;
		if (SpreadSheet.TASK_CATEGORY.equals(category)) node=NodeFactory.getInstance().createTask((Project)factory);
		else if (SpreadSheet.RESOURCE_CATEGORY.equals(category)) node=NodeFactory.getInstance().createResource((ResourcePool)factory);
		else throw new FieldParseException("Rows cannot be pasted into the "+category+" sheet");

		CommonSpreadSheetModel model=(CommonSpreadSheetModel)spreadsheet.getModel();
		int count=Math.min(cells.size(),fields.size());
		List<Integer> order=new ArrayList<>(count);
		for (int i=0;i<count;i++)
			order.add(i);
		// An actual finish is judged against the actual start, so the start is written first.
		int start=pastedColumn(cells,fields,count,"Field.actualStart");
		int finish=pastedColumn(cells,fields,count,"Field.actualFinish");
		if (start>=0&&finish>=0&&finish<start) {
			order.remove(Integer.valueOf(finish));
			order.add(order.indexOf(start)+1,finish);
		}
		for (int i:order){
			String valueS=cells.get(i);
			Field field=fields.get(i);
			try {
				field.setValue(node,model.getCache().getWalkersModel(),spreadsheet,valueS,model.getFieldContext());
			} catch (FieldParseException e) {
				logger.log(Level.FINE, "Failed to parse pasted value for field " + field.getId(), e);
				throw e;
			}
		}
		return node;
	}

	/** The index of a non-blank cell of the field, or -1. */
	private static int pastedColumn(List<String> cells,List<Field> fields,int count,String id){
		for (int i=0;i<count;i++)
			if (id.equals(fields.get(i).getId())&&!cells.get(i).isBlank())
				return i;
		return -1;
	}

	public static boolean pasteString(String s,SpreadSheet spreadsheet){
		CommonSpreadSheet.CellBlock block=spreadsheet.cellCommandBlock();
		int[] rows=block.rows();
		int[] cols=block.columns();
		if (rows.length>0&&cols.length>0){
			int result=pasteStringIntoSelection(s,spreadsheet,rows,cols);
			if (result==PASTE_APPLIED||result==PASTE_FAILED)
				return result==PASTE_APPLIED;
		}
		if (rows.length>0&&cols.length>0)
			return pasteString(s,spreadsheet,rows[0],cols[0]);
		return false;
	}

	/** Only the internal rows flavor: other JVM-local flavors share its MIME type but not its class. */
	public static boolean isNodeListFlavor(DataFlavor flavor) {
		return NODE_LIST_FLAVOR.equals(flavor);
	}

	private static DataFlavor createNodeListFlavor() {
		try {
			return new DataFlavor(NODE_LIST_MIME_TYPE);
		} catch (ClassNotFoundException e) {
			throw new IllegalStateException("Invalid local node-list data flavor", e);
		}
	}

	static final int PASTE_NOT_APPLICABLE = 0;
	static final int PASTE_APPLIED = 1;
	static final int PASTE_FAILED = 2;

	static int pasteStringIntoSelection(String s,SpreadSheet spreadsheet,int[] rows,int[] cols){
		if (rows.length==1&&cols.length==1)
			return PASTE_NOT_APPLICABLE;
		return paste(s,spreadsheet,(resolver,values)->PasteValuesCommand.pasteIntoSelection(resolver, pasteHost(spreadsheet), values, rows, cols));
	}

	/** The one paste skeleton: parse the table, resolve the sheet, then hand both to the validate-then-apply command. */
	private static int paste(String s,SpreadSheet spreadsheet,java.util.function.BiPredicate<SheetCellResolver,String[][]> command){
		String[][] values=parseClipboardTable(s);
		if (values.length==0||values[0].length==0)
			return PASTE_NOT_APPLICABLE;
		SheetCellResolver resolver=SheetCellResolver.of(spreadsheet);
		if (resolver==null)
			return PASTE_FAILED;
		spreadsheet.setPasteRefusal(null);
		return command.test(resolver,values)?PASTE_APPLIED:PASTE_FAILED;
	}

	private static String[][] parseClipboardTable(String s){
		List<List<String>> rows=parseRows(s);
		String[][] values=new String[rows.size()][];
		for (int i=0;i<values.length;i++)
			values[i]=rows.get(i).toArray(new String[0]);
		return values;
	}

	/** Rounding for the real write; the validation pass before it never writes. */
	private static PasteValuesCommand.Host pasteHost(SpreadSheet spreadsheet){
		FieldContext fieldContext=((CommonSpreadSheetModel)spreadsheet.getModel()).getFieldContext();
		return new PasteValuesCommand.Host(){
			@Override
			public boolean applying(BooleanSupplier pass){
				boolean round=fieldContext.isRound();
				fieldContext.setRound(true);
				try {
					return pass.getAsBoolean();
				} finally {
					fieldContext.setRound(round);
				}
			}

			@Override
			public void refused(Exception reason){
				spreadsheet.setPasteRefusal(reason);
			}
		};
	}
	public static boolean pasteString(String s,SpreadSheet spreadsheet,int row0, int col0){
		return paste(s,spreadsheet,(resolver,values)->PasteValuesCommand.pasteAt(resolver, pasteHost(spreadsheet), values, row0, col0))==PASTE_APPLIED;
	}
	public static void pasteStringLine(String s,SpreadSheet spreadsheet,int row0, int col0){
		pasteString(s,spreadsheet,row0,col0);
	}
	
}
