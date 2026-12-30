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
import java.awt.Component;
import java.awt.Container;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.Method;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.EventListener;
import java.util.EventObject;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.concurrent.ConcurrentHashMap;

import com.formdev.flatlaf.FlatClientProperties;
import javax.swing.CellEditor;
import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.JScrollPane;
import javax.swing.JComboBox;
import javax.swing.JTable;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.JViewport;
import javax.swing.InputMap;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.event.EventListenerList;
import javax.swing.event.ListSelectionEvent;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.table.TableCellEditor;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.JTextComponent;
import javax.swing.text.BadLocationException;
import javax.swing.text.Utilities;


import com.microproject.configuration.SpreadsheetCategoryIds;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.ChangeAwareComponent;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.model.cache.RevisionedProjectionIndex;
import com.microproject.ui.view.model.event.CacheListener;
import com.microproject.ui.view.model.event.CompositeCacheEvent;
import com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel;
import com.microproject.ui.view.spreadsheet.ReplaceCellsCommand;
import com.microproject.ui.view.spreadsheet.SheetCellResolver;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.ui.view.spreadsheet.SpreadSheetSearchContext;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.ui.view.spreadsheet.editor.KeyboardFocusable;
import com.microproject.ui.view.spreadsheet.editor.SpreadSheetCellEditorAdapter;
import com.microproject.ui.view.spreadsheet.editor.YesNoComboBoxEditor;
import com.microproject.ui.view.spreadsheet.editor.DependencySuggestionSupport;
import com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.ui.view.spreadsheet.selection.SpreadSheetSelectionModel;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.ui.view.views.SearchContext;
import com.microproject.ui.view.views.Searchable;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.configuration.Dictionary;
import com.microproject.field.Field;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;
import com.microproject.ui.util.FlatUiSupport;
/**
 *
 */
@SuppressWarnings("unchecked")
public class CommonSpreadSheet extends CommonTable implements CacheListener, SavableToWorkspace, Searchable {
	private static final Map<Class<?>, Optional<Method>> TEXT_FIELD_METHODS = new ConcurrentHashMap<>();
	private static final Logger logger = Logger.getLogger(CommonSpreadSheet.class.getName());
	/**
	 *
	 */
	private static final long serialVersionUID = 2541466281456673698L;
	public static final String RESOURCE_CATEGORY=SpreadsheetCategoryIds.RESOURCE;
	public static final String TASK_CATEGORY=SpreadsheetCategoryIds.TASK;
	private static final String COMMIT_AND_MOVE_DOWN_ACTION = "spreadsheet.commitAndMoveDown";
	private static final String COMPOSITION_PROPERTY = ImeTextInputSupport.COMPOSITION_PROPERTY;
	private static final int RECONVERSION_FOCUS_TIMEOUT_MILLIS = 1000;

	protected SpreadSheetSelectionModel selection;
	protected String spreadSheetCategory = null;
	protected SpreadSheetRowHeader rowHeader;
	protected SpreadSheetCorner corner;
	protected int lastEditingRow = -1;
	protected boolean canModifyColumns = true;
	protected boolean canSelectFieldArray = true;
	private PendingUndoSelection pendingUndoSelection;
	private boolean inputMethodEditingSessionActive;
	private final StringBuilder pendingReceivedText = new StringBuilder();
	private long editingGeneration;
	private boolean headerColumnSelectionActive;
	private boolean rowHeaderSelectionActive;

	public CommonSpreadSheet() {
		super();
		// Cells are painted and hit-tested left to right.
		com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
		getAccessibleContext().setAccessibleName(Messages.getString("SpreadSheet.accessibleName"));
		getAccessibleContext().setAccessibleDescription(Messages.getString("SpreadSheet.accessibleDescription"));
		setGridColor(ThemeColor.of(FlatUiSupport::tableGridColor));
		FlatUiSupport.applyDataSurface(this);
		putClientProperty("JTable.autoStartsEdit", Boolean.FALSE);
		putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
		setAutoCreateColumnsFromModel(false);
		// ETable installs F2 on its focused input map on macOS. It starts editing
		// the lead column of an all-column row selection before the document root-pane
		// can dispatch EditField, so it may edit a different field than the clicked
		// cell. F2 is registered exclusively by GraphicManager on the root pane.
		// The document root pane gives Escape priority to cancelling an active
		// sheet editor, then to stopping Format Painter. ETable's enabled ancestor
		// cancel action would consume Escape before that document command.
		removeAncestorShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
		removeRootPaneShortcutDuplicates(this);
		// ETable can also consume MSP's outline shortcuts from this ancestor map
		// while a cell editor owns focus. The document root pane is the sole
		// registration layer for these commands.
		removeAncestorShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT,
				java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
		removeAncestorShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT,
				java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
		enableInputMethods(true);
		addFocusListener(new FocusAdapter() {
			@Override public void focusLost(FocusEvent event) { stopTaskCellExtension(); }
		});
		addMouseListener(new java.awt.event.MouseAdapter() {
			@Override public void mousePressed(MouseEvent event) { stopTaskCellExtension(); }
		});
		rowHeader=new SpreadSheetRowHeader(this);
		rowHeader.setRowHeight(getRowHeight());

		setFocusCycleRoot(true);
	}

	private void removeAncestorShortcut(KeyStroke shortcut) {
		setInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,
			copyInputMapWithout(getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT), shortcut));
	}

	/** Removes spreadsheet-level copies of document shortcuts from both local maps. */
	protected static void removeRootPaneShortcutDuplicates(JComponent component, KeyStroke... extraShortcuts) {
		KeyStroke[] baseShortcuts = {KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0),
			KeyStroke.getKeyStroke("ctrl V"), KeyStroke.getKeyStroke("ctrl C"),
			KeyStroke.getKeyStroke("ctrl X"),
			KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, java.awt.event.InputEvent.CTRL_DOWN_MASK),
			KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, java.awt.event.InputEvent.SHIFT_DOWN_MASK),
			KeyStroke.getKeyStroke(KeyEvent.VK_SPACE,
					java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK)};
		KeyStroke[] shortcuts = java.util.stream.Stream.concat(java.util.Arrays.stream(baseShortcuts),
				java.util.Arrays.stream(extraShortcuts)).toArray(KeyStroke[]::new);
		for (int condition : new int[] {JComponent.WHEN_FOCUSED,
				JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT}) {
			component.setInputMap(condition, copyInputMapWithout(component.getInputMap(condition), shortcuts));
		}
	}

	private static InputMap copyInputMapWithout(InputMap source, KeyStroke... shortcuts) {
		if (source == null)
			return null;
		InputMap copy = new InputMap();
		copy.setParent(copyInputMapWithout(source.getParent(), shortcuts));
		KeyStroke[] keys = source.keys();
		if (keys != null) {
			for (KeyStroke key : keys) {
				if (!java.util.Arrays.asList(shortcuts).contains(key))
					copy.put(key, source.get(key));
			}
		}
		return copy;
	}
	public void cleanUp() {
		SpreadSheetCellEditorAdapter.releaseEditingTable(this);
		if (corner != null)
			corner.cleanUp();
		NodeModelCache currentCache = getCache();
		if (currentCache != null && getModel() instanceof CacheListener listener) {
			currentCache.removeNodeModelListener(listener);
		}
	}

	//helper
	public void setCache(NodeModelCache cache){
		((CommonSpreadSheetModel)getModel()).setCache(cache);
	}
	public NodeModelCache getCache(){
		var model = getCommonSpreadSheetModel();
		return model == null ? null : model.getCache();
	}

	public void setFieldArray(ArrayList<Field> fieldArray){
		clearHeaderColumnSelectionState();
		if (hasSelectionModel())
			getSelection().clearActiveCell();
		((SpreadSheetColumnModel)getColumnModel()).setFieldArray(fieldArray);
	}
	public ArrayList<Field> getFieldArray() {
		var model = getCommonSpreadSheetModel();
		return model == null ? new ArrayList<>() : model.getFieldArray();
	}

	/** Captures the live column layout without modifying a preset or an existing document snapshot. */
	public final SpreadSheetFieldArray getFieldArrayWithWidths(ArrayList<Field> fieldArray) {
		if (fieldArray == null) {
			fieldArray = getFieldArray();
		}
		SpreadSheetFieldArray result;
		if (fieldArray instanceof SpreadSheetFieldArray spreadSheetFieldArray) {
			result = spreadSheetFieldArray.clone();
		} else {
			result = new SpreadSheetFieldArray();
			result.addAll(fieldArray);
		}
		var cols = getColumnModel();
		var colWidths = new ArrayList<Integer>(cols.getColumnCount());
		var manualWidths = new ArrayList<Boolean>(cols.getColumnCount() + 1);
		colWidths.add(-1); //id column ignored
		manualWidths.add(false);
		var headerWraps = new ArrayList<Boolean>(cols.getColumnCount() + 1);
		headerWraps.add(true);
		var cellWraps = new ArrayList<Boolean>(cols.getColumnCount() + 1);
		cellWraps.add(false);
		var alignments = new ArrayList<Integer>(cols.getColumnCount() + 1);
		alignments.add(SpreadSheetFieldArray.ALIGN_DEFAULT);
		for (int i = 0; i < cols.getColumnCount(); i++) {
			colWidths.add(cols.getColumn(i).getWidth());
			Object identifier = cols.getColumn(i).getIdentifier();
			boolean manuallyAdjusted = cols instanceof SpreadSheetColumnModel spreadSheetColumns
					&& identifier instanceof Field field
					&& spreadSheetColumns.isWidthManuallyAdjusted(field.getId());
			manualWidths.add(manuallyAdjusted);
			headerWraps.add(!(cols instanceof SpreadSheetColumnModel spreadSheetColumns) || spreadSheetColumns.isHeaderWrap(i));
			cellWraps.add(cols instanceof SpreadSheetColumnModel spreadSheetColumns && spreadSheetColumns.isCellWrap(i));
			alignments.add(cols instanceof SpreadSheetColumnModel spreadSheetColumns ? spreadSheetColumns.getAlignment(i) : SpreadSheetFieldArray.ALIGN_DEFAULT);
		}
		result.setWidths(colWidths);
		result.setManualWidths(manualWidths);
		result.setHeaderWraps(headerWraps);
		result.setCellWraps(cellWraps);
		result.setAlignments(alignments);
		return result;
	}

	public final void setFieldArrayWithWidths(SpreadSheetFieldArray fieldArray) {
		if (fieldArray == null) return;
		SpreadSheetColumnModel columns = (SpreadSheetColumnModel) getColumnModel();
		// Configure before rebuilding: task sheets may auto-size during model
		// setup, before persisted widths would otherwise be applied.
		columns.applySavedWidthConfiguration(fieldArray);
		setFieldArray(fieldArray);
		columns.restoreSavedWidths();
		resizeAndRepaintHeader();
	}


	public void setRowHeight(int rowHeight) {
		super.setRowHeight(rowHeight);
		if (rowHeader!=null) rowHeader.setRowHeight(rowHeight);
	}
	protected void initRowHeader(CommonSpreadSheetModel spreadSheetModel){
		rowHeader.setModel(spreadSheetModel,new SpreadSheetRowHeaderColumnModel());
		rowHeader.createDefaultColumnsFromModel();
		if (selection != null) {
			rowHeader.setSelectionModel(selection.getRowSelection());
		}
	}

	protected void initModel(){


		GraphicConfiguration config=GraphicConfiguration.getInstance();
		setRowHeight(config.getRowHeight());
		setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		setCellSelectionEnabled(true);
	}

	protected void initListeners(){
	}

	@Override
	public void columnSelectionChanged(ListSelectionEvent event) {
		super.columnSelectionChanged(event);
		if (getTableHeader() != null)
			getTableHeader().repaint();
	}

	@Override
	public void valueChanged(ListSelectionEvent event) {
		super.valueChanged(event);
		if (rowHeader != null)
			rowHeader.repaint();
		if (!event.getValueIsAdjusting() && !projectionUpdateInProgress)
			rememberSelectedRowIdentities();
	}

	/** View rows selected when last seen, and what each showed, so an update can find them again. */
	private int[] rememberedRows = new int[0];
	private Object[] rememberedIdentities = new Object[0];
	/** What the row that Shift+click extends from showed, or null when that row was not selected. */
	private Object rememberedAnchor;
	private long rememberedTopologyRevision = -1L;
	/** True only inside {@link #beginProjectionUpdate()} and its finisher, while rows and selection disagree. */
	private boolean projectionUpdateInProgress;

	private void rememberSelectedRowIdentities() {
		int[] rows = getSelectedRows();
		if (rows.length == 0)
			return; // a cleared selection is kept apart: an update that clears it is what we undo
		Object[] identities = new Object[rows.length];
		for (int i = 0; i < rows.length; i++)
			identities[i] = rowIdentity(rows[i]);
		rememberedRows = rows;
		rememberedIdentities = identities;
		int anchor = java.util.Arrays.binarySearch(rows, getSelectionModel().getAnchorSelectionIndex());
		rememberedAnchor = anchor < 0 ? null : identities[anchor];
		rememberedTopologyRevision = projectionTopologyRevision();
	}

	private long projectionTopologyRevision() {
		NodeModelCache cache = getCache();
		return cache == null || cache.getVisibleNodes() == null ? -1L
				: cache.getVisibleNodes().getProjectionIndex().topologyRevision();
	}

	/**
	 * Called by the model before it reports the rows of one cache update. While those rows are reported one
	 * interval at a time the selected indexes do not yet match the table, so selection listeners are not told.
	 * The returned step must run when all rows have been reported, also after a failure: it selects the same
	 * items again and tells the listeners once. A value update that leaves the rows in place does nothing.
	 */
	Runnable beginProjectionUpdate() {
		if (projectionUpdateInProgress || getSelectedRowCount() == 0
				|| projectionTopologyRevision() == rememberedTopologyRevision)
			return () -> {};
		SelectionSnapshot snapshot = captureSelection();
		projectionUpdateInProgress = true;
		return () -> {
			try {
				if (snapshot != null) {
					clearSelection();
					if (snapshot.headerColumns() && snapshot.columns().length > 0)
						restoreColumnAndAllRows(snapshot.columns()[0]);
					else
						restoreSelection(snapshot);
					rememberSelectedRowIdentities();
				}
			} finally {
				projectionUpdateInProgress = false;
			}
			com.microproject.ui.view.spreadsheet.selection.event.SpreadSheetNodeSelectionListener
					.publishCurrentSelection(this);
		};
	}

	/** The selection by what its rows show; columns do not move when rows do, so they stay indexes. */
	private record SelectionSnapshot(Object[] identities, Object anchor, Object lead, Object active,
			int[] columns, int columnAnchor, int columnLead, int activeColumn, boolean explicitRange,
			boolean headerColumns, boolean rowHeader) {
	}

	/** @return null when what the selected rows showed is not known. */
	private SelectionSnapshot captureSelection() {
		// The model may already show the new order, so the identities were remembered with the selection.
		int[] rows = getSelectedRows();
		Object[] identities = rememberedIdentities;
		if (!hasSelectionModel() || !java.util.Arrays.equals(rows, rememberedRows))
			return null;
		int activeRow = getSelection().getActiveRow();
		int rowAnchor = getSelectionModel().getAnchorSelectionIndex(), rowLead = getSelectionModel().getLeadSelectionIndex();
		Object activeIdentity = null, anchorIdentity = null, leadIdentity = null;
		for (int i = 0; i < rows.length; i++) {
			if (identities[i] == null) return null;
			if (rows[i] == activeRow) activeIdentity = identities[i];
			if (rows[i] == rowAnchor) anchorIdentity = identities[i];
			if (rows[i] == rowLead) leadIdentity = identities[i];
		}
		return new SelectionSnapshot(identities, anchorIdentity, leadIdentity, activeIdentity, getSelectedColumns(),
				getColumnModel().getSelectionModel().getAnchorSelectionIndex(),
				getColumnModel().getSelectionModel().getLeadSelectionIndex(), getSelection().getActiveColumn(),
				getSelection().hasExplicitCellRange(), headerColumnSelectionActive, rowHeaderSelectionActive);
	}

	/** Selects the snapshot's surviving items where they are now; a removed item is not replaced. */
	private void restoreSelection(SelectionSnapshot snapshot) {
		java.util.Map<Object, Integer> viewRows = new java.util.IdentityHashMap<>();
		for (int row = 0, rowCount = getRowCount(); row < rowCount; row++) {
			Object identity = rowIdentity(row);
			if (identity != null) viewRows.putIfAbsent(identity, row);
		}
		int[] restored = new int[snapshot.identities().length];
		for (int i = 0; i < restored.length; i++)
			restored[i] = viewRows.getOrDefault(snapshot.identities()[i], -1);
		restoreSelectedRows(restored);
		if (getSelectedRowCount() == 0)
			return;
		var columnModel = getColumnModel().getSelectionModel();
		for (int column : snapshot.columns())
			if (column >= 0 && column < getColumnCount()) columnModel.addSelectionInterval(column, column);
		// Re-adding intervals moves the endpoints. Restore only still-selected
		// identities, without selecting additional cells or changing the range mode.
		SheetSelectionShape.restoreEndpoints(getSelectionModel(),
			viewRows.getOrDefault(snapshot.anchor(), -1), viewRows.getOrDefault(snapshot.lead(), -1));
		SheetSelectionShape.restoreEndpoints(columnModel, snapshot.columnAnchor(), snapshot.columnLead());
		headerColumnSelectionActive = snapshot.headerColumns();
		rowHeaderSelectionActive = snapshot.rowHeader();
		int activeColumn = snapshot.activeColumn();
		if (snapshot.active() == null || activeColumn < 0 || activeColumn >= getColumnCount())
			return;
		// When the active item itself is gone, the active cell stays in its column within what is still selected.
		int activeRow = viewRows.getOrDefault(snapshot.active(), getSelectionModel().getMaxSelectionIndex());
		if (snapshot.explicitRange()) getSelection().setActiveCellInRange(activeRow, activeColumn);
		else getSelection().setActiveCell(activeRow, activeColumn);
	}

	/**
	 * Selects exactly these view rows again after an update, a command or a reload. Shift+click keeps extending
	 * from the item the user started with, wherever it is now; without it, from the first row.
	 */
	public final void restoreSelectedRows(int[] viewRows) {
		int anchor = -1;
		if (rememberedAnchor != null)
			for (int row : viewRows)
				if (row >= 0 && row < getRowCount() && rowIdentity(row) == rememberedAnchor) {
					anchor = row;
					break;
				}
		selectRowsFromAnchor(viewRows, anchor);
	}

	/**
	 * Selects exactly these view rows, ignoring rows outside the table. Adding rows one by one leaves the last
	 * one as the anchor, so the anchor is always set afterwards: to {@code anchorRow}, or to the first selected
	 * row when {@code anchorRow} is not among them.
	 */
	protected final void selectRowsFromAnchor(int[] viewRows, int anchorRow) {
		var rowModel = getSelectionModel();
		boolean adjusting = rowModel.getValueIsAdjusting();
		rowModel.setValueIsAdjusting(true);
		try {
			rowModel.clearSelection();
			for (int row : viewRows)
				if (row >= 0 && row < getRowCount())
					rowModel.addSelectionInterval(row, row);
			if (!rowModel.isSelectionEmpty())
				rowModel.setAnchorSelectionIndex(anchorRow >= 0 && rowModel.isSelectedIndex(anchorRow)
						? anchorRow : rowModel.getMinSelectionIndex());
		} finally {
			rowModel.setValueIsAdjusting(adjusting);
		}
	}

	/**
	 * @return Returns the selection.
	 */
	public SpreadSheetSelectionModel getSelection() {
		return selection;
	}
	public boolean isCellEditing(int row, int col) {
		return isEditing() && getEditingRow() == row && getEditingColumn() == col;
	}

	// ---------------------------------------------------------------------
	// Editing entry points
	// ---------------------------------------------------------------------

	private void startEditingCurrentCell(boolean caretAtEnd) {
		startEditingCurrentCell(caretAtEnd, false);
	}

	private void startEditingCurrentCell(boolean caretAtEnd, boolean clearTextOnStart) {
		EditableCellTarget target = resolveEditableCellTarget();
		if (target == null)
			return;
		inputMethodEditingSessionActive = false;
		startEditingAtTarget(target, new StartEditEvent(this, caretAtEnd, null, clearTextOnStart, !caretAtEnd && !clearTextOnStart), text -> {
			if (clearTextOnStart) {
				text.setText("");
			}
			if (caretAtEnd) {
				positionEditorCaretToEnd(text);
			}
		});
	}

	private boolean startClearingCurrentCell() {
		EditableCellTarget target = resolveEditableCellTarget();
		if (target == null)
			return false;
		if (!isCellEditable(target.row, target.column))
			return false;
		startEditingCurrentCell(false, true);
		return true;
	}

	private void startEditingFromTypedKey(KeyEvent e) {
		EditableCellTarget target = resolveEditableCellTarget();
		if (target == null)
			return;
		if (isYesNoListCell(target.row, target.column)) {
			startListEditing(target, e.getKeyChar());
			return;
		}
		inputMethodEditingSessionActive = false;
		final boolean clearTextOnStart = shouldClearFieldOnTypedDigit(target.row, target.column, e.getKeyChar());
		final char typedChar = e.getKeyChar();
		startEditingAtTarget(target, new StartEditEvent(this, false, Character.valueOf(typedChar), clearTextOnStart, false), text -> {
			applyTypedChar(text, typedChar, clearTextOnStart);
		});
	}

	private void insertReceivedText(String text) {
		if (text == null || text.isEmpty())
			return;
		EditableCellTarget target = resolveEditableCellTarget();
		if (target == null)
			return;
		if (isYesNoListEditor()) {
			openListPopup((JComboBox<?>) editorComp, text.charAt(0));
			return;
		}
		if (!isEditing() && isYesNoListCell(target.row, target.column)) {
			startListEditing(target, text.charAt(0));
			return;
		}
		final boolean startNewEdit = !isEditing();
		pendingReceivedText.append(text);
		if (startNewEdit) {
			inputMethodEditingSessionActive = false;
			startEditingAtTarget(target, new StartEditEvent(this, false, null, false, false), editorText -> {
				flushReceivedText(editorText, true);
			});
			return;
		}
		SwingUtilities.invokeLater(() -> {
			requestEditorFocus();
			JTextComponent editorText = getEditorTextComponent();
			if (editorText == null)
				return;
			flushReceivedText(editorText, false);
		});
	}

	private void startEditingFromInputMethod(InputMethodEvent e) {
		EditableCellTarget target = resolveEditableCellTarget();
		if (target == null)
			return;
		if (isYesNoListCell(target.row, target.column)) {
			startListEditing(target, null);
			return;
		}
		inputMethodEditingSessionActive = true;
		startEditingAtTarget(target, new StartEditEvent(this, false, null, false, false), text -> {
			dispatchInputMethodEvent(text, e);
		});
	}

	private final ImeTextInputSupport.ConvertKeyTracker convertKeyTracker = new ImeTextInputSupport.ConvertKeyTracker();

	private void startEditingForReconversion(KeyEvent e) {
		EditableCellTarget target = resolveEditableCellTarget();
		if (target == null)
			return;
		startEditingAtTarget(target, new StartEditEvent(this, false, null, false, false), text -> {
			text.selectAll();
			requestReconversion(text, editingGeneration);
		});
	}

	private void startEditingAtTarget(EditableCellTarget target, StartEditEvent startEvent, EditorStartAction action) {
		if (target == null)
			return;
		if (!editCellAt(target.row, target.column, startEvent))
			return;
		SwingUtilities.invokeLater(() -> {
			requestEditorFocus();
			JTextComponent text = getEditorTextComponent();
			if (text == null)
				return;
			// Outline shortcuts are owned by the document root pane.  Swing text
			// editors inherit platform bindings for Alt+Shift+Left/Right, which
			// otherwise consume MSP's outdent/indent keystrokes before the root map
			// can dispatch the canonical command.
			removeDocumentHierarchyShortcutBindings(text);
			// NameCellComponent reuses a composite editor.  Its wrapper can carry
			// a fresh UI-delegate InputMap when the second edit begins, so clear the
			// same inherited bindings from the editor hierarchy as well.  The
			// document root-pane remains the only owner/action registration layer.
			if (editorComp instanceof JComponent editor && editor != text)
				removeDocumentHierarchyShortcutBindings(editor);
			if (action != null) {
				action.apply(text);
			}
		});
	}

	private static void removeDocumentHierarchyShortcutBindings(JComponent component) {
		KeyStroke right = KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT,
				java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK);
		KeyStroke left = KeyStroke.getKeyStroke(KeyEvent.VK_LEFT,
				java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK);
		component.setInputMap(JComponent.WHEN_FOCUSED,
				copyInputMapWithout(component.getInputMap(JComponent.WHEN_FOCUSED), right, left));
		component.setInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,
				copyInputMapWithout(component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT), right, left));
	}

	private static void removeDocumentHierarchyShortcutsOnFocus(JComponent component) {
		FocusAdapter listener = new FocusAdapter() {
			@Override public void focusGained(FocusEvent event) {
				component.removeFocusListener(this);
				removeDocumentHierarchyShortcutBindings(component);
			}
		};
		component.addFocusListener(listener);
	}

	// ---------------------------------------------------------------------
	// Input dispatch
	// ---------------------------------------------------------------------

	@Override
	protected void processKeyEvent(KeyEvent e) {
		if (e != null && !isEditing() && com.microproject.ui.util.WorkspaceRibbonShortcut.dispatchBeforeTooltip(this, e))
			return;
		if (e != null && !isEditing() && handleTaskCellExtension(e)) {
			e.consume();
			return;
		}
		// An IME that consumed the Convert press still lets the release through (#2019).
		boolean convertPressMissed = convertKeyTracker.releaseWithoutPress(e);
		if (convertPressMissed && !isEditing()) {
			startEditingForReconversion(e);
			e.consume();
			return;
		}
		if (e != null && e.getID() == KeyEvent.KEY_TYPED && shouldTreatAsReceivedText(e) && !shouldSuppressReceivedText(e)) {
			insertReceivedText(String.valueOf(e.getKeyChar()));
			e.consume();
			return;
		}
		// editCellAt() attaches the editor synchronously, while the editor focus is
		// transferred on the next EDT turn. A physical keyboard can deliver another
		// printable key in that window. It still arrives at the table, where JTable
		// would otherwise discard it. Route all such text through the same pending
		// buffer used for IME input; the editor's own events do not pass through here.
		if (e != null && e.getID() == KeyEvent.KEY_TYPED && isEditing()
				&& shouldStartTypingEdit(e) && !shouldSuppressReceivedText(e)) {
			insertReceivedText(String.valueOf(e.getKeyChar()));
			e.consume();
			return;
		}
		if (e != null && !isEditing()) {
			if (handleTaskSheetReduceSelection(e)) {
				e.consume();
				return;
			}
			if (e.getID() == KeyEvent.KEY_PRESSED)
				collapseRowBeforeExtension(e);
			if (e.getID() == KeyEvent.KEY_PRESSED && (moveInsideTaskCellRange(e) || moveActiveCellWithArrowKey(e))) {
				e.consume();
				return;
			}
			if (e.getID() == KeyEvent.KEY_PRESSED && e.getKeyCode() == KeyEvent.VK_DOWN && e.isAltDown()
					&& !e.isControlDown() && !e.isShiftDown() && !e.isMetaDown()) {
				// Alt+Down opens the list of a Yes/No cell, as for any Office drop-down.
				EditableCellTarget listTarget = resolveEditableCellTarget();
				if (listTarget != null && isYesNoListCell(listTarget.row, listTarget.column)
						&& startListEditing(listTarget, null)) {
					e.consume();
					return;
				}
			}
			if (e.getID() == KeyEvent.KEY_PRESSED && handleHierarchyNavigationKeyEvent(e)) {
				e.consume();
				return;
			}
			if (e.getID() == KeyEvent.KEY_PRESSED && isClearCellKey(e)) {
				if (handleClearCellKey(e)) {
					e.consume();
					return;
				}
				if (startClearingCurrentCell()) {
					e.consume();
					return;
				}
			}
			if (e.getID() == KeyEvent.KEY_PRESSED && isReconversionKey(e)) {
				startEditingForReconversion(e);
				e.consume();
				return;
			}
			if (e.getID() == KeyEvent.KEY_TYPED && shouldStartTypingEdit(e)) {
				startEditingFromTypedKey(e);
				e.consume();
				return;
			}
		}
		super.processKeyEvent(e);
		// Without an active cell the Swing key map performs the move and selects one cell.
		if (e != null && e.getID() == KeyEvent.KEY_PRESSED && !isEditing() && !e.isShiftDown()
				&& isNavigationKey(e.getKeyCode()) && hasSelectionModel()
				&& getSelectedRowCount() == 1 && getSelectedColumnCount() == 1)
			selectRowOfActiveCell(getSelection().getActiveRow(), getSelection().getActiveColumn());
	}

	/**
	 * Whether this sheet highlights the complete row of the active cell, as a plain
	 * click does (#347). Keyboard moves normally keep the same selection state.
	 */
	protected boolean selectsWholeRowWithActiveCell() {
		return false;
	}

	/** Whether a keyboard move to this view row should highlight its whole row. */
	protected boolean selectsWholeRowOnKeyboardMove(int row) {
		return selectsWholeRowWithActiveCell();
	}

	/** Moves the active cell using the sheet's keyboard highlight policy for the destination row. */
	protected void moveActiveCellTo(int row, int column) {
		changeSelection(row, column, false, false);
		selectRowOfActiveCell(row, column);
	}

	private void selectRowOfActiveCell(int row, int column) {
		if (!hasSelectionModel() || row < 0 || row >= getRowCount()
				|| column < 0 || column >= getColumnCount() || !selectsWholeRowOnKeyboardMove(row))
			return;
		selectRowAndAllColumns(row);
		setRowHeaderSelectionActive(false);
		getSelection().setActiveCell(row, column);
	}

	/** The selection is only the highlight of the active cell's row, not a chosen row or range. */
	public final boolean isWholeRowAroundActiveCell() {
		return hasSelectionModel() && !headerColumnSelectionActive && !rowHeaderSelectionActive
				&& !getSelection().hasExplicitCellRange() && getSelectedRowCount() == 1
				&& getSelectedColumnCount() == getColumnCount()
				&& getSelectedRow() == getSelection().getActiveRow() && getSelection().getActiveColumn() >= 0;
	}

	/** The view rows and columns that a command reading or writing cell values acts on. */
	public record CellBlock(int[] rows, int[] columns) {
	}

	/** The selection, narrowed to the active cell while the row around it is only highlighted. */
	public CellBlock cellCommandBlock() {
		return cellCommandBlock(getSelectedRows());
	}

	/** As {@link #cellCommandBlock()}, for rows captured before an edit was finished. */
	public CellBlock cellCommandBlock(int[] selectedRows) {
		if (isWholeRowAroundActiveCell())
			return new CellBlock(new int[] {getSelection().getActiveRow()},
					new int[] {getSelection().getActiveColumn()});
		return new CellBlock(selectedRows, getSelectedColumns());
	}

	/** A cell range extended with Shift starts from the active cell, not from the highlighted row. */
	private void collapseRowBeforeExtension(KeyEvent event) {
		if (!event.isShiftDown() || event.isAltDown() || event.isMetaDown()
				|| event.getKeyCode() == KeyEvent.VK_TAB || event.getKeyCode() == KeyEvent.VK_ENTER
				|| event.isControlDown() && (event.getKeyCode() == KeyEvent.VK_LEFT
						|| event.getKeyCode() == KeyEvent.VK_RIGHT)
				|| !isNavigationKey(event.getKeyCode()) || !selectsWholeRowWithActiveCell()
				|| !isWholeRowAroundActiveCell())
			return;
		changeSelection(getSelection().getActiveRow(), getSelection().getActiveColumn(), false, false);
	}

	private static boolean isNavigationKey(int keyCode) {
		return switch (keyCode) {
		case KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_HOME,
				KeyEvent.VK_END, KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN, KeyEvent.VK_TAB,
				KeyEvent.VK_ENTER -> true;
		default -> false;
		};
	}


	// Per sheet and intentionally transient: selection mode is not saved with a project.
	private transient TaskCellExtension taskCellExtension;

	private record TaskCellExtension(int anchorRow, int anchorColumn, int activeRow, int activeColumn,
			RevisionedProjectionIndex projection, java.util.List<String> orderedFields) {
		TaskCellExtension withActive(int row, int column) {
			return new TaskCellExtension(anchorRow, anchorColumn, row, column, projection, orderedFields);
		}
	}

	private void publishTaskCellExtension(boolean enabled) {
		var document = SwingUtilities.getAncestorOfClass(com.microproject.ui.frame.DocumentFrame.class, this);
		if (document instanceof com.microproject.ui.frame.DocumentFrame frame)
			frame.setTaskCellExtensionVisible(enabled);
	}

	private void stopTaskCellExtension() {
		if (taskCellExtension == null) return;
		taskCellExtension = null;
		publishTaskCellExtension(false);
	}

	private java.util.List<String> taskCellExtensionFields() {
		var fields = new java.util.ArrayList<String>();
		var model = getSpreadSheetModel();
		for (int column = 0; column < getColumnCount(); column++) {
			var field = model == null ? null : model.getFieldInViewColumn(column);
			fields.add(field == null ? null : field.getId());
		}
		return fields;
	}

	private boolean handleTaskCellExtension(KeyEvent key) {
		if (key.getID() != KeyEvent.KEY_PRESSED) return false;
		int code = key.getKeyCode();
		boolean plain = !key.isShiftDown() && !key.isControlDown() && !key.isAltDown() && !key.isMetaDown();
		if (code == KeyEvent.VK_F8 && plain
				&& SpreadSheetCategories.taskSpreadsheetCategory.equals(getSpreadSheetCategory())
				&& !inputMethodEditingSessionActive && !isEditorCompositionActive()) {
			if (taskCellExtension != null) {
				selectionIntentChanged();
				stopTaskCellExtension();
				return true;
			}
			if (!hasSelectionModel() || getCache() == null) return false;
			int row = getSelection().getActiveRow(), column = getSelection().getActiveColumn();
			if (row < 0 || row >= getRowCount() || column < 0 || column >= getColumnCount()
					|| !isCellSelected(row, column)) return false;
			var projection = getCache().getVisibleNodes().getProjectionIndex();
			selectionIntentChanged();
			taskCellExtension = new TaskCellExtension(row, column, row, column, projection, taskCellExtensionFields());
			publishTaskCellExtension(true);
			return true;
		}
		TaskCellExtension mode = taskCellExtension;
		if (mode == null) return false;
		if (code == KeyEvent.VK_ESCAPE && plain) {
			selectionIntentChanged();
			stopTaskCellExtension();
			// Do not intercept the document's existing Escape command.
			return false;
		}
		boolean arrow = code == KeyEvent.VK_UP || code == KeyEvent.VK_DOWN
			|| code == KeyEvent.VK_LEFT || code == KeyEvent.VK_RIGHT;
		if (!arrow || !plain) {
			// Ordinary edit/navigation/clipboard shortcuts retain their existing routes.
			if (code != KeyEvent.VK_SHIFT && code != KeyEvent.VK_CONTROL && code != KeyEvent.VK_ALT
					&& code != KeyEvent.VK_META && code != KeyEvent.VK_F8) stopTaskCellExtension();
			return false;
		}
		if (getCache() == null || mode.projection() != getCache().getVisibleNodes().getProjectionIndex()
				|| !mode.orderedFields().equals(taskCellExtensionFields()) || !hasSelectionModel()
				|| mode.activeRow() != getSelection().getActiveRow()
				|| mode.activeColumn() != getSelection().getActiveColumn()
				|| !isCellSelected(mode.activeRow(), mode.activeColumn())) {
			// A projection refresh may reuse a visible index for a different task.
			// Retire the mode and do not extend on the stale address.
			stopTaskCellExtension();
			return true;
		}
		int row = mode.activeRow() + (code == KeyEvent.VK_UP ? -1 : code == KeyEvent.VK_DOWN ? 1 : 0);
		int column = mode.activeColumn() + (code == KeyEvent.VK_LEFT ? -1 : code == KeyEvent.VK_RIGHT ? 1 : 0);
		if (row < 0 || row >= getRowCount() || column < 0 || column >= getColumnCount()) return true;
		selectionIntentChanged();
		headerColumnSelectionActive = false;
		rowHeaderSelectionActive = false;
		getSelection().getRowSelection().setSelectionInterval(mode.anchorRow(), row);
		getSelection().getColumnSelection().setSelectionInterval(mode.anchorColumn(), column);
		setTaskCellRangeActiveCell(row, column);
		taskCellExtension = mode.withActive(row, column);
		scrollRectToVisible(getCellRect(row, column, true));
		return true;
	}

	private transient TaskRangeCursor taskRangeCursor;

	private record TaskRangeCursor(RevisionedProjectionIndex projection, ProjectionRowKey rowKey, String fieldId,
			java.util.List<String> selectedFields) {}

	/** Adopt a rectangular gesture without replacing Swing's independent range anchor. */
	protected void setTaskCellRangeActiveCell(int row, int column) {
		var model = getSpreadSheetModel();
		var projection = getCache() == null ? null : getCache().getVisibleNodes().getProjectionIndex();
		int modelRow = row >= 0 && row < getRowCount() ? convertRowIndexToModel(row) : -1;
		ProjectionRowKey rowKey = projection != null && modelRow >= 0 && modelRow < projection.size()
			? projection.keyAt(modelRow) : null;
		var field = model == null ? null : model.getFieldInViewColumn(column);
		taskRangeCursor = new TaskRangeCursor(projection, rowKey, field == null ? null : field.getId(),
			selectedTaskRangeFields(model));
		getSelection().setActiveCellInRange(row, column);
	}

	private java.util.List<String> selectedTaskRangeFields(SpreadSheetModel model) {
		var ids = new java.util.ArrayList<String>();
		if (model != null) {
			for (int column : getSelectedColumns()) {
				var field = model.getFieldInViewColumn(column);
				ids.add(field == null ? null : field.getId());
			}
		}
		return ids;
	}

	private boolean moveInsideTaskCellRange(KeyEvent event) {
		if (!SpreadSheetCategories.taskSpreadsheetCategory.equals(getSpreadSheetCategory())
				|| !hasSelectionModel() || !getSelection().hasExplicitCellRange()
				|| isRowHeaderSelectionActive() || isHeaderColumnSelectionActive()
				|| event.isControlDown() || event.isMetaDown() || event.isAltDown())
			return false;
		boolean byColumn = event.getKeyCode() == KeyEvent.VK_ENTER;
		if (!byColumn && event.getKeyCode() != KeyEvent.VK_TAB) return false;
		selectionIntentChanged();
		SpreadSheetSelectionModel selection = getSelection();
		var rows = selection.getRowSelection();
		var columns = selection.getColumnSelection();
		int rowStart = rows.getMinSelectionIndex();
		int columnStart = columns.getMinSelectionIndex();
		int height = rows.getMaxSelectionIndex() - rowStart + 1;
		int width = columns.getMaxSelectionIndex() - columnStart + 1;
		var projection = getCache() == null ? null : getCache().getVisibleNodes().getProjectionIndex();
		var cursor = taskRangeCursor;
		if (cursor == null || cursor.projection() != projection
				|| !cursor.selectedFields().equals(selectedTaskRangeFields(getSpreadSheetModel()))) {
			// A changed projection may reuse view row indices for different task IDs.
			// Keep the old stable field when it is still selected, but retire the stale traversal.
			restoreTaskRangeCursor(cursor, projection);
			return true;
		}
		int row = selection.getActiveRow();
		int column = selection.getActiveColumn();
		if (rowStart < 0 || columnStart < 0 || height != getSelectedRowCount()
				|| width != getSelectedColumnCount() || row < rowStart || row >= rowStart + height
				|| column < columnStart || column >= columnStart + width || (long) height * width <= 1) {
			selection.setActiveCell(row, column);
			return false;
		}
		// Chosen wrap order for microProject: Enter cycles column-major, Tab row-major.
		long offset = byColumn ? (long) (column - columnStart) * height + row - rowStart
			: (long) (row - rowStart) * width + column - columnStart;
		long next = Math.floorMod(offset + (event.isShiftDown() ? -1 : 1), (long) height * width);
		int nextRow = rowStart + (int) (byColumn ? next % height : next / width);
		int nextColumn = columnStart + (int) (byColumn ? next / height : next % width);
		setTaskCellRangeActiveCell(nextRow, nextColumn);
		scrollRectToVisible(getCellRect(nextRow, nextColumn, true));
		return true;
	}

	private void restoreTaskRangeCursor(TaskRangeCursor cursor, RevisionedProjectionIndex projection) {
		var selection = getSelection();
		if (cursor != null && cursor.rowKey() != null && cursor.fieldId() != null && projection != null) {
			int modelRow = projection.rowForKey(cursor.rowKey());
			int row = modelRow < 0 ? -1 : convertRowIndexToView(modelRow);
			var model = getSpreadSheetModel();
			int matchingColumn = -1;
			if (model != null && row >= 0 && selection.getRowSelection().isSelectedIndex(row)) {
				for (int column : getSelectedColumns()) {
					var field = model.getFieldInViewColumn(column);
					if (field != null && cursor.fieldId().equals(field.getId())) {
						if (matchingColumn >= 0) {
							selection.clearActiveCell();
							return;
						}
						matchingColumn = column;
					}
				}
			}
			if (matchingColumn >= 0) {
				selection.setActiveCell(row, matchingColumn);
				return;
			}
		}
		selection.clearActiveCell();
	}

	/**
	 * Keeps keyboard navigation anchored to the explicit active cell.  A whole
	 * row or header-column selection deliberately has a broader JTable range,
	 * whose lead index is not the cell that the user clicked.  Arrow navigation
	 * must use the visible active coordinate instead of that incidental lead.
	 */
	private boolean moveActiveCellWithArrowKey(KeyEvent event) {
		if (headerColumnSelectionActive || event.isMetaDown() || event.isAltDown() || !hasSelectionModel())
			return false;
		int row = getSelection().getActiveRow();
		int column = getSelection().getActiveColumn();
		if (row < 0 || column < 0)
			return false;
		int targetRow = row;
		int targetColumn = column;
		boolean shift = event.isShiftDown();
		boolean control = event.isControlDown();
		if (shift && extendSelectionWithKey(event, row, column))
			return true;
		switch (event.getKeyCode()) {
		case KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN -> {
			if (shift)
				return false;
			// Microsoft Project: Ctrl+Left / Ctrl+Right = first / last field in the
			// row; Ctrl+Up / Ctrl+Down = first / last row.
			switch (event.getKeyCode()) {
			case KeyEvent.VK_LEFT -> targetColumn = control ? 0 : targetColumn - 1;
			case KeyEvent.VK_RIGHT -> targetColumn = control ? getColumnCount() - 1 : targetColumn + 1;
			case KeyEvent.VK_UP -> targetRow = control ? 0 : targetRow - 1;
			default -> targetRow = control ? Math.max(0, lastNavigableRow()) : targetRow + 1;
			}
		}
		// Microsoft Project: Tab / Shift+Tab move one field right / left.
		case KeyEvent.VK_TAB -> {
			if (control)
				return false;
			targetColumn += shift ? -1 : 1;
		}
		case KeyEvent.VK_ENTER -> {
			if (control || getSelectedRowCount() > 1 || !(selectsWholeRowWithActiveCell() && isWholeRowAroundActiveCell())
					&& !SpreadSheetCategories.taskSpreadsheetCategory.equals(getSpreadSheetCategory()))
				return false;
			targetRow += shift ? -1 : 1;
		}
		// Microsoft Project: Home / End move to the first / last field of the
		// row; Ctrl+Home / Ctrl+End move to the first field of the first row and
		// the last field of the last task row.
		case KeyEvent.VK_HOME -> {
			if (shift)
				return false;
			targetColumn = 0;
			if (control)
				targetRow = 0;
		}
		case KeyEvent.VK_END -> {
			if (shift)
				return false;
			targetColumn = getColumnCount() - 1;
			if (control)
				targetRow = Math.max(0, lastNavigableRow());
		}
		// The Swing action moves from the lead column, which a whole-row selection leaves on the last field.
		case KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN -> {
			if (shift || control || !selectsWholeRowWithActiveCell())
				return false;
			int page = Math.max(1, getVisibleRect().height / Math.max(1, getRowHeight()));
			targetRow = event.getKeyCode() == KeyEvent.VK_PAGE_UP
				? Math.max(0, row - page)
				: Math.max(row, Math.min(lastNavigableRow(), row + page));
		}
		default -> {
			return false;
		}
		}
		if (targetRow < 0 || targetRow >= getRowCount() || targetColumn < 0 || targetColumn >= getColumnCount())
			return true;
		moveActiveCellTo(targetRow, targetColumn);
		scrollRectToVisible(getCellRect(targetRow, targetColumn, true));
		return true;
	}


	/**
	 * Microsoft Project "Select in a view": Shift+Home / Shift+End extend the
	 * selection to the first / last field of the row, Ctrl+Shift+Home / End to the
	 * first field of the first row / last field of the last row, Ctrl+Shift+Up /
	 * Down to the first / last row, and Shift+PageUp / PageDown by one page.
	 * The range grows from the selection anchor to the moving end, which becomes
	 * the active cell as it does for F8 extension.
	 */
	private boolean extendSelectionWithKey(KeyEvent event, int row, int column) {
		boolean control = event.isControlDown();
		int targetRow = row;
		int targetColumn = column;
		switch (event.getKeyCode()) {
		case KeyEvent.VK_HOME -> {
			targetColumn = 0;
			if (control)
				targetRow = 0;
		}
		case KeyEvent.VK_END -> {
			targetColumn = getColumnCount() - 1;
			if (control)
				targetRow = Math.max(0, lastNavigableRow());
		}
		case KeyEvent.VK_UP -> {
			if (!control)
				return false;
			targetRow = 0;
		}
		case KeyEvent.VK_DOWN -> {
			if (!control)
				return false;
			targetRow = Math.max(0, lastNavigableRow());
		}
		case KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN -> {
			if (control)
				return false;
			int page = Math.max(1, getVisibleRect().height / Math.max(1, getRowHeight()));
			targetRow = event.getKeyCode() == KeyEvent.VK_PAGE_UP
				? Math.max(0, row - page)
				: Math.min(Math.max(0, lastNavigableRow()), row + page);
		}
		default -> {
			return false;
		}
		}
		if (targetRow >= getRowCount() || targetColumn >= getColumnCount())
			return true;
		changeSelection(targetRow, targetColumn, false, true);
		scrollRectToVisible(getCellRect(targetRow, targetColumn, true));
		return true;
	}

	/**
	 * The last row Ctrl+End moves to.  Sheets with trailing blank rows override
	 * this to stop at the last real row, as Microsoft Project does.
	 */
	protected int lastNavigableRow() {
		return getRowCount() - 1;
	}

	@Override
	protected void processInputMethodEvent(InputMethodEvent e) {
		if (e != null && shouldStartInputMethodEdit(e)) {
			stopTaskCellExtension();
			inputMethodEditingSessionActive = true;
		}
		if (e != null && !isEditing() && shouldStartInputMethodEdit(e)) {
			startEditingFromInputMethod(e);
			e.consume();
			return;
		}
		if (e != null && isEditing() && dispatchInputMethodEvent(getEditorTextComponent(), e)) {
			e.consume();
			return;
		}
		super.processInputMethodEvent(e);
	}

	// ---------------------------------------------------------------------
	// Input classification
	// ---------------------------------------------------------------------

	private boolean shouldStartTypingEdit(KeyEvent e) {
		if (e == null)
			return false;
		if (e.isControlDown() || e.isAltDown() || e.isMetaDown())
			return false;
		char c = e.getKeyChar();
		return c != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(c);
	}

	private boolean shouldTreatAsReceivedText(KeyEvent e) {
		if (e == null || e.getID() != KeyEvent.KEY_TYPED)
			return false;
		if (e.isControlDown() || e.isAltDown() || e.isMetaDown())
			return false;
		char c = e.getKeyChar();
		return c != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(c) && c > 0x7f;
	}

	private boolean shouldSuppressReceivedText(KeyEvent e) {
		if (e == null)
			return false;
		return inputMethodEditingSessionActive || isEditorCompositionActive();
	}

	private boolean shouldStartInputMethodEdit(InputMethodEvent e) {
		return e.getID() == InputMethodEvent.INPUT_METHOD_TEXT_CHANGED && e.getText() != null;
	}

	private boolean isReconversionKey(KeyEvent e) {
		return e.getKeyCode() == KeyEvent.VK_CONVERT && !e.isControlDown() && !e.isAltDown() && !e.isMetaDown();
	}

	/** Shift+Backspace is selection-only in Project's Windows Task Sheet. */
	private boolean handleTaskSheetReduceSelection(KeyEvent event) {
		if (!SpreadSheetCategories.taskSpreadsheetCategory.equals(getSpreadSheetCategory())
				|| !event.isShiftDown() || event.isControlDown() || event.isAltDown() || event.isMetaDown())
			return false;
		if (event.getID() == KeyEvent.KEY_TYPED)
			return event.getKeyChar() == '\b'; // do not let the companion event clear the newly selected cell
		if (event.getID() != KeyEvent.KEY_PRESSED || event.getKeyCode() != KeyEvent.VK_BACK_SPACE)
			return false;
		if (hasSelectionModel()) {
			int row = getSelection().getActiveRow();
			int column = getSelection().getActiveColumn();
			if (row < 0 || row >= getRowCount() || !getSelectionModel().isSelectedIndex(row))
				row = getSelectedRow();
			if (column < 0 || column >= getColumnCount() || !getColumnModel().getSelectionModel().isSelectedIndex(column))
				column = getSelectedColumn();
			if (row >= 0 && column >= 0) {
				changeSelection(row, column, false, false);
				scrollRectToVisible(getCellRect(row, column, true));
			}
		}
		return true;
	}

	private boolean isClearCellKey(KeyEvent e) {
		if (e.getID() == KeyEvent.KEY_PRESSED) {
			return e.getKeyCode() == KeyEvent.VK_BACK_SPACE && !e.isControlDown() && !e.isAltDown() && !e.isMetaDown();
		}
		return e.getID() == KeyEvent.KEY_TYPED && e.getKeyChar() == '\b' && !e.isControlDown() && !e.isAltDown() && !e.isMetaDown();
	}

	// ---------------------------------------------------------------------
	// Input method helpers
	// ---------------------------------------------------------------------

	// ---------------------------------------------------------------------
	// Text initialization helpers
	// ---------------------------------------------------------------------

	private void requestReconversion(JTextComponent text, long generation) {
		if (text == null)
			return;
		requestEditorFocus();
		if (isCurrentReconversionTarget(text, generation)
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == text) {
			ImeTextInputSupport.requestReconversion(text);
			return;
		}

		final Timer[] timeout = new Timer[1];
		FocusAdapter focusListener = new FocusAdapter() {
			@Override
			public void focusGained(FocusEvent event) {
				text.removeFocusListener(this);
				if (timeout[0] != null)
					timeout[0].stop();
				if (isCurrentReconversionTarget(text, generation))
					ImeTextInputSupport.requestReconversion(text);
			}
		};
		timeout[0] = new Timer(RECONVERSION_FOCUS_TIMEOUT_MILLIS, event -> {
			text.removeFocusListener(focusListener);
			((Timer) event.getSource()).stop();
		});
		text.addFocusListener(focusListener);
		timeout[0].setRepeats(false);
		timeout[0].start();
		text.requestFocusInWindow();
	}

	private boolean isCurrentReconversionTarget(JTextComponent text, long generation) {
		return generation == editingGeneration && isEditing() && getEditorTextComponent() == text;
	}

	private boolean shouldClearFieldOnTypedDigit(int row, int column, char typedChar) {
		if (!Character.isDigit(typedChar))
			return false;
		SpreadSheetModel model = getSpreadSheetModel();
		if (model == null)
			return false;
		Field field = model.getFieldInViewColumn(column);
		return field != null && field.isDate() && (field.isStartValue() || field.isEndValue());
	}

	/**
	 * Gives specialised spreadsheets a chance to handle Backspace before it is
	 * interpreted as clearing the lead cell.  In particular, a full-column
	 * selection is not a cell selection.
	 */
	protected boolean handleClearCellKey(KeyEvent e) {
		return false;
	}

	private void positionEditorCaretToEnd() {
		positionEditorCaretToEnd(getEditorTextComponent());
	}

	private void requestEditorFocus() {
		JTextComponent text = getEditorTextComponent();
		if (text != null) {
			text.requestFocusInWindow();
			return;
		}
		if (editorComp instanceof Component) {
			(editorComp).requestFocusInWindow();
		}
	}

	private JTextComponent getEditorTextComponent() {
		if (!(editorComp instanceof Component component)) {
			return null;
		}
		if (component instanceof NameCellComponent nameCellComponent) {
			var textComponent = nameCellComponent.getTextComponent();
			if (textComponent instanceof JTextComponent text) {
				return text;
			}
			return null;
		}
		if (component instanceof JTextComponent textComponent) {
			return textComponent;
		}
		Optional<Method> method = TEXT_FIELD_METHODS.computeIfAbsent(component.getClass(), type -> {
			try {
				return Optional.of(type.getMethod("getTextField"));
			} catch (NoSuchMethodException ignored) {
				return Optional.empty();
			}
		});
		try {
			if (method.isEmpty())
				return null;
			var textField = method.get().invoke(component);
			if (textField instanceof JTextComponent text) {
				return text;
			}
		} catch (Exception ignored) {
			// Ignore; not all editors expose a text field accessor.
		}
		return null;
	}

	private EditableCellTarget resolveEditableCellTarget() {
		int row = hasSelectionModel() ? getSelection().getActiveRow() : -1;
		int column = getCurrentViewColumn();
		if (row < 0)
			row = getCurrentRow();
		if (row < 0 && getRowCount() > 0) {
			row = 0;
		}
		if (column < 0 && getColumnCount() > 0) {
			column = 0;
		}
		if (row < 0 || column < 0) {
			return null;
		}
		return new EditableCellTarget(row, column);
	}

	private void resetEditorHorizontalOffset(JTextComponent text) {
		if (text instanceof JTextField textField) {
			textField.setScrollOffset(0);
		}
	}

	private void positionEditorCaretToEnd(JTextComponent text) {
		if (text == null)
			return;
		resetEditorHorizontalOffset(text);
		text.setCaretPosition(text.getDocument().getLength());
	}

	private CommonSpreadSheetModel getCommonSpreadSheetModel() {
		var model = getModel();
		return model instanceof CommonSpreadSheetModel commonModel ? commonModel : null;
	}

	private SpreadSheetModel getSpreadSheetModel() {
		var model = getModel();
		return model instanceof SpreadSheetModel spreadSheetModel ? spreadSheetModel : null;
	}

	private boolean hasSelectionModel() {
		return getSelection() != null;
	}

	private boolean hasRowHeaderSelection() {
		return rowHeaderSelectionActive;
	}

	private void selectRows(SpreadSheetSelectionModel selection, int startRow, int endRow) {
		if (getRowCount() > 0) {
			selection.getRowSelection().setSelectionInterval(startRow, endRow);
		}
	}

	private void selectColumns(SpreadSheetSelectionModel selection, int startColumn, int endColumn) {
		if (getColumnCount() > 0) {
			selection.getColumnSelection().setSelectionInterval(startColumn, endColumn);
		}
	}

	private ArrayList<Node> collectSelectedNodes() {
		var rows = getSelectedRows();
		var nodes = new ArrayList<Node>(rows.length);
		for (int viewRow : rows){
			Node node = getNodeAtViewRow(viewRow);
			if (node != null) nodes.add(node);
		}
		return nodes;
	}

	private ArrayList<Object> collectSelectedNodeImpls() {
		var rows = getSelectedRows();
		var nodes = new ArrayList<Object>(rows.length);
		for (int viewRow : rows){
			Node node = getNodeAtViewRow(viewRow);
			if (node != null) nodes.add(node.getImpl());
		}
		return nodes;
	}

	private ArrayList<Field> collectSelectedFields() {
		var columns = getSelectedColumns();
		var fields = new ArrayList<Field>(columns.length);
		SpreadSheetModel model = getSpreadSheetModel();
		if (model == null)
			return fields;
		for (int column : columns) {
			Field field = model.getFieldInViewColumn(column);
			if (field != null)
				fields.add(field);
		}
		return fields;
	}

	private ArrayList<Field> collectSelectableFields() {
		var fieldArray = getFieldArray();
		var fields = new ArrayList<Field>(fieldArray.size());
		fields.addAll(fieldArray);
		if (fields.size()>0) fields.remove(0); //ID not selectable
		return fields;
	}

	private void applyTypedChar(JTextComponent text, char typedChar, boolean clearTextOnStart) {
		if (text == null)
			return;
		if (clearTextOnStart) {
			text.setText("");
		}
		text.setText(String.valueOf(typedChar));
		positionEditorCaretToEnd(text);
		stabilizeDateEditorSelection(text);
	}

	private void applyReceivedText(JTextComponent text, String receivedText, boolean startNewEdit) {
		if (text == null)
			return;
		if (startNewEdit) {
			text.setText(receivedText);
		} else {
			text.replaceSelection(receivedText);
		}
		positionEditorCaretToEnd(text);
		stabilizeDateEditorSelection(text);
	}

	/** Applies every received character that arrived before the editor was ready. */
	private void flushReceivedText(JTextComponent text, boolean startNewEdit) {
		if (text == null || pendingReceivedText.isEmpty())
			return;
		String receivedText = pendingReceivedText.toString();
		pendingReceivedText.setLength(0);
		applyReceivedText(text, receivedText, startNewEdit);
	}

	private void stabilizeDateEditorSelection(JTextComponent text) {
		if (!(editorComp instanceof DateEditor.ExtDateField)) {
			return;
		}
		SwingUtilities.invokeLater(() -> {
			JTextComponent currentText = getEditorTextComponent();
			if (currentText == null || currentText != text) {
				return;
			}
			currentText.setSelectionStart(currentText.getDocument().getLength());
			currentText.setSelectionEnd(currentText.getDocument().getLength());
			currentText.setCaretPosition(currentText.getDocument().getLength());
		});
	}

	private boolean dispatchInputMethodEvent(JTextComponent text, InputMethodEvent sourceEvent) {
		if (text == null || sourceEvent == null)
			return false;
		InputMethodEvent editorEvent = copyInputMethodEvent(text, sourceEvent);
		if (editorEvent == null)
			return false;
		requestEditorFocus();
		text.dispatchEvent(editorEvent);
		return true;
	}

	private InputMethodEvent copyInputMethodEvent(Component target, InputMethodEvent sourceEvent) {
		if (target == null || sourceEvent == null)
			return null;
		AttributedCharacterIterator text = sourceEvent.getText();
		return new InputMethodEvent(target, sourceEvent.getID(), sourceEvent.getWhen(), text,
			sourceEvent.getCommittedCharacterCount(), sourceEvent.getCaret(), sourceEvent.getVisiblePosition());
	}

	private boolean isEditorCompositionActive() {
		JTextComponent text = getEditorTextComponent();
		if (!(text instanceof JComponent component)) {
			return false;
		}
		return ImeTextInputSupport.isCompositionActive(component);
	}

	private static final class EditableCellTarget {
		private final int row;
		private final int column;

		private EditableCellTarget(int row, int column) {
			this.row = row;
			this.column = column;
		}
	}

	private interface EditorStartAction {
		void apply(JTextComponent text);
	}

	private void installEditorCommitActions(JComponent component, final int row, final int column) {
		if (component == null)
			return;
		InputMap inputMap = component.getInputMap(JComponent.WHEN_FOCUSED);
		ActionMap actionMap = component.getActionMap();
		inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), COMMIT_AND_MOVE_DOWN_ACTION);
		actionMap.put(COMMIT_AND_MOVE_DOWN_ACTION, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			public void actionPerformed(ActionEvent e) {
				if (ImeTextInputSupport.isCompositionActive(component))
					return; // Enter confirms the IME composition, not the cell
				if (component instanceof javax.swing.JTextField text && DependencySuggestionSupport.acceptSelection(text))
					return; // Enter adopted the highlighted dependency candidate; the next Enter commits the cell
				CellEditor editor = getCellEditor();
				if (editor == null)
					return;
				if (isYesNoListEditor())
					adoptPopupSelection((JComboBox<?>) editorComp);
				boolean stopped = editor.stopCellEditing();
				if (stopped) {
					moveSelectionDownAfterCommit(row, column);
				}
			}
		});
		if (SpreadSheetCategories.taskSpreadsheetCategory.equals(getSpreadSheetCategory())) {
			installEditorTab(component, row, column, 1);
			installEditorTab(component, row, column, -1);
		}
	}

	private void installEditorTab(JComponent component, int row, int column, int direction) {
		int traversal = direction > 0 ? KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS
				: KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS;
		KeyStroke stroke = KeyStroke.getKeyStroke(KeyEvent.VK_TAB, direction > 0 ? 0 : InputEvent.SHIFT_DOWN_MASK);
		// Otherwise AWT consumes Tab before the focused editor's Swing key map sees it.
		var keys = new java.util.HashSet<>(component.getFocusTraversalKeys(traversal));
		if (keys.remove(stroke))
			component.setFocusTraversalKeys(traversal, keys);
		String key = direction > 0 ? "sheetCommitNextField" : "sheetCommitPreviousField";
		component.getInputMap(JComponent.WHEN_FOCUSED).put(stroke, key);
		component.getActionMap().put(key, new AbstractAction() {
			@Override public void actionPerformed(ActionEvent event) {
				if (!isCellEditing(row, column) || isEditorCompositionActive())
					return;
				commitAndTab(row, column, direction);
			}
		});
	}

	/** An open cell entry is something to save, although its document does not hold it yet. */
	@Override
	public void setCellEditor(TableCellEditor editor) {
		super.setCellEditor(editor);
		var document = SwingUtilities.getAncestorOfClass(com.microproject.ui.frame.DocumentFrame.class, this);
		if (document instanceof com.microproject.ui.frame.DocumentFrame frame)
			frame.cellEntryChanged();
	}

	/**
	 * Commits the open cell entry before an operation that must see it, such as a save.
	 *
	 * @return false when the entry cannot be committed: an input method is still composing, or the value is
	 *         rejected. The entry then stays in its editor.
	 */
	public boolean commitPendingEntry() {
		if (!isEditing()) return true;
		if (isEditorCompositionActive()) return false;
		var editor = getCellEditor();
		var delegate = editor instanceof SpreadSheetCellEditorAdapter a ? a.getDelegate() : editor;
		if (delegate instanceof DateEditor date && !date.acceptsNavigation()) return false;
		var resolver = SheetCellResolver.of(this);
		var source = resolver == null ? null : resolver.resolve(getEditingRow(), getEditingColumn());
		return stopEditorKeepingRejectedText(editor, resolver, source);
	}

	private boolean stopEditorKeepingRejectedText(TableCellEditor editor, SheetCellResolver resolver,
			SheetCellResolver.Cell source) {
		var text = getEditorTextComponent();
		String draft = text == null ? null : text.getText();
		lastException = null;
		if (isYesNoListEditor()) adoptPopupSelection((JComboBox<?>) editorComp);
		if ((getCellEditor() != editor || editor.stopCellEditing()) && lastException == null) return true;
		// JTable may already have removed the editor before a domain write reports failure.
		// Reopen through the normal edit gateway, preserving the rejected text for correction.
		if (!isEditing() && draft != null && source != null) {
			var old = resolver.locateVisible(source);
			if (old != null && editCellAt(old.viewRow(), old.viewColumn(),
					new StartEditEvent(this, false, null, false, false))) {
				moveActiveCellTo(old.viewRow(), old.viewColumn());
				var restored = getEditorTextComponent();
				if (restored != null) restored.setText(draft);
				requestEditorFocus();
			}
		}
		return false;
	}

	/** Resolve and lock the intended destination before committing; a commit can re-sort the view. */
	private void commitAndTab(int row, int column, int direction) {
		var resolver = SheetCellResolver.of(this);
		if (resolver == null) return;
		var source = resolver.resolve(row, column);
		if (source == null) return;
		var editor = getCellEditor();
		if (editor == null) return;
		var delegate = editor instanceof SpreadSheetCellEditorAdapter a ? a.getDelegate() : editor;
		if (delegate instanceof DateEditor date && !date.acceptsNavigation()) return;
		var target = nextEditableField(resolver, row, column, direction);
		var reservation = reserveCellEditor(target == null ? null : target.node());
		if (reservation == null) return;
		try (reservation) {
			if (!stopEditorKeepingRejectedText(editor, resolver, source)) return;
			if (target == null) {
				requestFocusInWindow();
				return;
			}
			var now = resolver.locateVisible(target);
			if (now == null || !isCellEditable(now.viewRow(), now.viewColumn())) return;
			int r = now.viewRow(), c = now.viewColumn();
			// Do not select a destination for which the editor refuses to open.
			var start = new StartEditEvent(this, true, null, false, false);
			start.prelockedNode = now.node();
			if (editCellAt(r, c, start)) {
				moveActiveCellTo(r, c);
				scrollRectToVisible(getCellRect(r, c, true));
				reservation.retain();
			}
		}
	}

	protected CollaborationHelper.EditorReservation reserveCellEditor(Node node) {
		return CollaborationHelper.reserveTaskEditor(node, this);
	}

	private SheetCellResolver.Cell nextEditableField(SheetCellResolver resolver, int row, int column, int step) {
		int count = getColumnCount();
		for (int r = row, c = column + step; r >= 0 && r < getRowCount(); r += step, c = step > 0 ? 0 : count - 1) {
			for (; c >= 0 && c < count; c += step) {
				var cell = resolver.resolve(r, c);
				if (cell != null && isCellEditable(r, c)) return cell;
			}
		}
		return null;
	}

	protected boolean acquireCellEditLock(Node node) {
		return CollaborationHelper.tryLockObject(null, node, this, "edit");
	}

	private void moveSelectionDownAfterCommit(final int row, final int column) {
		rememberPendingUndoSelection(row, column);
		SwingUtilities.invokeLater(new Runnable() {
			public void run() {
				if (getRowCount() <= 0 || getColumnCount() <= 0)
					return;
				int targetRow = Math.min(Math.max(row + 1, 0), getRowCount() - 1);
				int targetColumn = Math.min(Math.max(column, 0), getColumnCount() - 1);
				requestFocusInWindow();
				moveActiveCellTo(targetRow, targetColumn);
				scrollRectToVisible(getCellRect(targetRow, targetColumn, true));
			}
		});
	}

	private void rememberPendingUndoSelection(int row, int column) {
		Node node = null;
		Object impl = null;
		SpreadSheetModel model = getSpreadSheetModel();
		if (model != null && row >= 0 && row < getRowCount()) {
			node = model.getNodeInRow(row);
			impl = (node == null) ? null : node.getImpl();
		}
		int followRow = Math.min(Math.max(row + 1, 0), Math.max(getRowCount() - 1, 0));
		int followColumn = Math.min(Math.max(column, 0), Math.max(getColumnCount() - 1, 0));
		pendingUndoSelection = new PendingUndoSelection(node, impl, row, column, followRow, followColumn);
	}

	public PendingUndoSelection consumePendingUndoSelection(int currentRow, int currentColumn) {
		PendingUndoSelection selection = pendingUndoSelection;
		pendingUndoSelection = null;
		if (selection == null)
			return null;
		if (selection.followRow() != currentRow || selection.followColumn() != currentColumn)
			return null;
		return selection;
	}

	public static record PendingUndoSelection(Node node, Object impl, int row, int column, int followRow, int followColumn) {}

	private static final class StartEditEvent extends EventObject {
		private static final long serialVersionUID = 1L;
		private final boolean caretAtEnd;
		private final Character typedChar;
		private final boolean clearTextOnStart;
		private final boolean selectAllOnStart;
		private Node prelockedNode;

		private StartEditEvent(Object source, boolean caretAtEnd, Character typedChar, boolean clearTextOnStart, boolean selectAllOnStart) {
			super(source);
			this.caretAtEnd = caretAtEnd;
			this.typedChar = typedChar;
			this.clearTextOnStart = clearTextOnStart;
			this.selectAllOnStart = selectAllOnStart;
		}
	}

	// ---------------------------------------------------------------------
	// Yes/No list editing (issue #899)
	// ---------------------------------------------------------------------

	/** Keys typed before the list popup is shown; they only move its highlight. */
	private final StringBuilder pendingListKeys = new StringBuilder();

	/** True when the cell is edited by choosing Yes/No (or Task Mode) from a list. */
	protected boolean isYesNoListCell(int row, int column) {
		if (row < 0 || column < 0 || row >= getRowCount() || column >= getColumnModel().getColumnCount()
				|| !isCellEditable(row, column))
			return false;
		TableCellEditor editor = getCellEditor(row, column);
		if (editor instanceof SpreadSheetCellEditorAdapter adapter)
			editor = adapter.getDelegate();
		return editor instanceof YesNoComboBoxEditor;
	}

	/**
	 * Starts editing a Yes/No cell and shows its list. A click on the active cell,
	 * F2, Alt+Down and typed characters all arrive here, so the popup rule has one
	 * owner; a typed character only moves the highlight to its item.
	 */
	protected boolean startListEditing(int row, int column, Character typedChar) {
		inputMethodEditingSessionActive = false;
		return editCellAt(row, column, new StartEditEvent(this, false, typedChar, false, false));
	}

	private boolean startListEditing(EditableCellTarget target, Character typedChar) {
		return target != null && startListEditing(target.row, target.column, typedChar);
	}

	private boolean isYesNoListEditor() {
		return isEditing() && editorComp instanceof JComboBox<?> combo
				&& Boolean.TRUE.equals(combo.getClientProperty(YesNoComboBoxEditor.LIST_CLIENT_PROPERTY));
	}

	/** Shows the list of the editor that was just started and applies queued typed keys. */
	private void openListPopup(JComboBox<?> combo, Character typedChar) {
		if (typedChar != null)
			pendingListKeys.append(typedChar);
		SwingUtilities.invokeLater(() -> {
			if (!isEditing() || editorComp != combo) {
				pendingListKeys.setLength(0);
				return;
			}
			combo.requestFocusInWindow();
			if (!combo.isShowing()) {
				pendingListKeys.setLength(0);
				return;
			}
			if (!combo.isPopupVisible())
				combo.showPopup();
			applyPendingListKeys(combo);
		});
	}

	private void applyPendingListKeys(JComboBox<?> combo) {
		String keys = pendingListKeys.toString();
		pendingListKeys.setLength(0);
		for (int i = 0; i < keys.length(); i++) {
			int index = listIndexForKey(combo, keys.charAt(i));
			if (index >= 0 && combo.getUI().getAccessibleChild(combo, 0) instanceof ComboPopup popup) {
				popup.getList().setSelectedIndex(index);
				popup.getList().ensureIndexIsVisible(index);
			}
		}
	}

	/** The item a typed character selects: the label's first letter, else y/n/1/0 as Yes/No. */
	static int listIndexForKey(JComboBox<?> combo, char key) {
		String typed = String.valueOf(key).toLowerCase(java.util.Locale.ROOT);
		for (int i = 0; i < combo.getItemCount(); i++) {
			if (String.valueOf(combo.getItemAt(i)).toLowerCase(java.util.Locale.ROOT).startsWith(typed))
				return i;
		}
		Boolean value = com.microproject.field.BooleanText.parse(null, typed);
		return value == null ? -1 : value ? 0 : 1;
	}

	/** Makes the highlighted item of an open list the editor value before an Enter commit. */
	private static void adoptPopupSelection(JComboBox<?> combo) {
		if (combo.isPopupVisible() && combo.getUI().getAccessibleChild(combo, 0) instanceof ComboPopup popup) {
			Object item = popup.getList().getSelectedValue();
			if (item != null)
				combo.setSelectedItem(item);
		}
	}

	//editing for example
	public int[] finishCurrentOperations(){
		int[] rows=null;
		if (isEditing()){
			lastEditingRow = getEditingRow();
			CellEditor editor=getCellEditor();
			if (editor!=null){
				rows=getSelectedRows();
				editor.stopCellEditing();

			}
		}
		inputMethodEditingSessionActive = false;
		pendingReceivedText.setLength(0);
		return rows;
	}




	//node selection
	protected EventListenerList selectionNodeListenerList = new EventListenerList();

	public void addSelectionNodeListener(SelectionNodeListener l) {
	    selectionNodeListenerList.add(SelectionNodeListener.class, l);
	}
	public void removeSelectionNodeListener(SelectionNodeListener l) {
	    selectionNodeListenerList.remove(SelectionNodeListener.class, l);
	}
	public SelectionNodeListener[] getSelectionNodeListeners() {
		return selectionNodeListenerList.getListeners(SelectionNodeListener.class);
	}
	public void fireContentsChanged(Object source, List<? extends Node> nodes, Node currentNode) {
		if (projectionUpdateInProgress) return;
		Object[] listeners = selectionNodeListenerList.getListenerList();
		SelectionNodeEvent e = null;
		for (int i = listeners.length - 2; i >= 0; i -= 2) {
			if (listeners[i] == SelectionNodeListener.class) {
				if (e == null) {
					e = new SelectionNodeEvent(source,
							SelectionNodeEvent.SELECTION_CHANGED, nodes, currentNode,getSpreadSheetCategory());
				}
				((SelectionNodeListener) listeners[i + 1]).selectionChanged(e);
			}
		}
	}


    public EventListener[] getSelectionNodeListeners(Class<? extends EventListener> listenerType) {
    	return selectionNodeListenerList.getListeners(listenerType);
    }

    public boolean isNodeDeletable(Node node) {
    	return true;
    }
    public boolean isNodeCuttable(Node node) {
    	return true;
    }
    public List<Node> getSelectedDeletableRows() {
    	var list = getSelectedNodes();
        list.removeIf(node -> !isNodeDeletable(node));
    	return list;

    }
    public List<Node> getSelectedCuttableRows(List<Node> nodes) {
        if (nodes != null)
            nodes.removeIf(node -> !isNodeCuttable(node));
    	return nodes;

    }
    public ArrayList<Node> getSelectedNodes(){
        var model = getSpreadSheetModel();
        if (model == null) {
        	return new ArrayList<Node>();
        }
		return collectSelectedNodes();
    }
    public ArrayList<Object> getSelectedNodesImpl(){
        var model = getSpreadSheetModel();
        if (model == null) {
        	return new ArrayList<Object>();
        }
		return collectSelectedNodeImpls();
    }
    public ArrayList<Field> getSelectedFields(){
    	if (hasRowHeaderSelection()) return null;
		return collectSelectedFields();
    }
    public ArrayList<Field> getSelectableFields(){
    	return collectSelectableFields();
    }

	public Object getCurrentRowImpl() {
		Node selected = getNodeAtViewRow(getSelectedRow());
		return selected == null ? null : selected.getImpl();
	}

	public Node getCurrentRowNode() {
		return getNodeAtViewRow(getCurrentRow());
	}

    public Node getNodeAtRow(int row) {
        var model = getSpreadSheetModel();
        if (model == null || row < 0 || row >= getRowCount()) return null;
        return model.getNodeInRow(row);
    }

	/** Resolves a visible view row to its domain node, accounting for sorting and filtering. */
	public Node getNodeAtViewRow(int viewRow) {
		var model = getSpreadSheetModel();
		if (model == null || viewRow < 0 || viewRow >= getRowCount()) return null;
		int modelRow = convertRowIndexToModel(viewRow);
		if (modelRow < 0 || modelRow >= model.getRowCount()) return null;
		return model.getNodeForDisplayRow(modelRow);
	}
    public int getCurrentRow() {
        int row = getSelectedRow();
        if (row == -1)
        	row = getEditingRow();
        if (row == -1)
        	row = lastEditingRow;
		// JTable shifts the selection for each interval while the cache already has
		// the final row count. Do not publish an intermediate row to command listeners.
		return row >= 0 && row < getRowCount() ? row : -1;

    }

    protected boolean cellEditable=true;

	public boolean isCellEditable(int row,int col) {
		return (cellEditable)?super.isCellEditable(row,col):false;
	}
	public void setCellEditable(boolean cellEditable) {
		this.cellEditable = cellEditable;
	}
    // edit triggered by click
	public boolean editCellAt(int row, int column, EventObject e){
		Node prelocked = e instanceof StartEditEvent start ? start.prelockedNode : null;
		if (!(e instanceof MouseEvent mouse) || mouse.getClickCount() >= 2)
			stopTaskCellExtension();
		if (row < 0 || column < 0 || row >= getRowCount() || column >= getColumnCount()) {
			return false;
		}
		if (e == null)
			e = new StartEditEvent(this, true, null, false, false);
		if (e instanceof MouseEvent me && me.getClickCount() < 2) {
			return false;
		}
		SpreadSheetModel model = getSpreadSheetModel();
		if (column > 0 && model != null) {
			var node = model.getNodeForDisplayRow(convertRowIndexToModel(row));
			if (node != null && node != prelocked && !acquireCellEditLock(node)) {
				return false;
    		}
		}
		editingGeneration++;
		var editingStarted = super.editCellAt(row, column, e);
    	if (editingStarted && editorComp != null) {
    		configureEditorComponentAfterStart(row, column, e);
		if (e instanceof StartEditEvent start && isYesNoListEditor())
			openListPopup((JComboBox<?>) editorComp, start.typedChar);
		// JTable attaches the editor synchronously, but the real F2/click route
		// must transfer keyboard focus before the next physical key arrives.
		SwingUtilities.invokeLater(this::requestEditorFocus);
		if (e instanceof StartEditEvent start && start.caretAtEnd)
			keepCaretAtEndAfterFocus();
    	}
		return editingStarted;
	}

	/**
	 * F2 puts the caret at the end of the cell text.  The editor's text field
	 * receives focus later than the caret is placed, and focus can reformat the
	 * text (date fields) or select it all, so place the caret again once the
	 * focus has settled.
	 */
	private void keepCaretAtEndAfterFocus() {
		var text = getEditorTextComponent();
		if (text == null)
			return;
		text.putClientProperty(FlatClientProperties.SELECT_ALL_ON_FOCUS_POLICY, FlatClientProperties.SELECT_ALL_ON_FOCUS_POLICY_NEVER);
		var generation = editingGeneration;
		Runnable place = () -> {
			if (generation == editingGeneration && isEditing() && getEditorTextComponent() == text)
				positionEditorCaretToEnd(text);
		};
		if (text.isFocusOwner()) {
			SwingUtilities.invokeLater(place);
			return;
		}
		text.addFocusListener(new FocusAdapter() {
			@Override
			public void focusGained(FocusEvent event) {
				text.removeFocusListener(this);
				SwingUtilities.invokeLater(place);
			}
		});
	}

	@Override
	public void removeEditor() {
		editingGeneration++;
		super.removeEditor();
	}

	/**
	 * A one-line text field leaves Ctrl+Shift+Home / End unbound, so the key would fall
	 * through to the table's "extend the selection to the first / last row" binding, which
	 * ends the edit and moves the table selection.  While a cell is edited these keys select
	 * the text up to the start / end of the input (#2873).
	 */
	private static void installEditorSelectionKeys(JTextComponent text) {
		var inputMap = text.getInputMap(JComponent.WHEN_FOCUSED);
		var toBegin = KeyStroke.getKeyStroke(KeyEvent.VK_HOME, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
		var toEnd = KeyStroke.getKeyStroke(KeyEvent.VK_END, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
		if (inputMap.get(toBegin) == null)
			inputMap.put(toBegin, DefaultEditorKit.selectionBeginAction);
		if (inputMap.get(toEnd) == null)
			inputMap.put(toEnd, DefaultEditorKit.selectionEndAction);
		// Likewise Ctrl+Home / Ctrl+End would fall through to the table's "first / last row" move (#2884).
		var caretToBegin = KeyStroke.getKeyStroke(KeyEvent.VK_HOME, InputEvent.CTRL_DOWN_MASK);
		var caretToEnd = KeyStroke.getKeyStroke(KeyEvent.VK_END, InputEvent.CTRL_DOWN_MASK);
		if (inputMap.get(caretToBegin) == null)
			inputMap.put(caretToBegin, DefaultEditorKit.beginAction);
		if (inputMap.get(caretToEnd) == null)
			inputMap.put(caretToEnd, DefaultEditorKit.endAction);
	}

	private void configureEditorComponentAfterStart(int row, int column, EventObject e) {
		Component component;
		var nameCell = false;
		if (editorComp instanceof NameCellComponent nameCellComponent) {
			nameCell = true;
			component = nameCellComponent.getTextComponent();
			if (component instanceof JComponent jComponent) {
				installEditorCommitActions(jComponent, row, column);
			}
		} else {
			component = editorComp;
		}
		if (editorComp instanceof JComponent jComponent) {
			installEditorCommitActions(jComponent, row, column);
		}

		var selectAll = true;
		var caretAtEnd = false;
		Character typedChar = null;
		var clearTextOnStart = false;
		if (e instanceof StartEditEvent startEditEvent) {
			selectAll = false;
			caretAtEnd = startEditEvent.caretAtEnd;
			typedChar = startEditEvent.typedChar;
			clearTextOnStart = startEditEvent.clearTextOnStart;
			selectAll = startEditEvent.selectAllOnStart;
		} else if (e == null) {
			selectAll = false;
			caretAtEnd = true;
		}

		var text = component instanceof JTextComponent textComponent ? textComponent : getEditorTextComponent();
		if (text != null) {
			installEditorCommitActions(text, row, column);
		}
		var shouldUseKeyboardFocusableSelectAll = !(caretAtEnd || typedChar != null);
		if (component instanceof KeyboardFocusable keyboardFocusable && shouldUseKeyboardFocusableSelectAll) {
			keyboardFocusable.selectAll(selectAll);
		}
		if (text == null) {
			return;
		}
		// The editor may be reused and its UI delegate can reinstall the
		// platform Alt+Shift+Arrow bindings during configure/start.  Remove them
		// synchronously, before focus is transferred, so the second edit cannot
		// consume the keystroke before the document root-pane route sees it.
		removeDocumentHierarchyShortcutBindings(text);
		installEditorSelectionKeys(text);
		if (editorComp instanceof JComponent editor && editor != text)
			removeDocumentHierarchyShortcutBindings(editor);
		removeDocumentHierarchyShortcutsOnFocus(text);
		if (editorComp instanceof JComponent editor && editor != text)
			removeDocumentHierarchyShortcutsOnFocus(editor);

		var mouseEditingNameCell = nameCell && e instanceof MouseEvent;
		if (nameCell && !mouseEditingNameCell) {
			resetEditorHorizontalOffset(text);
		}
		if (clearTextOnStart) {
			text.setText(typedChar == null ? "" : String.valueOf(typedChar));
			if (nameCell) {
				resetEditorHorizontalOffset(text);
			}
			text.setCaretPosition(text.getDocument().getLength());
			selectAll = false;
		} else if (typedChar != null) {
			text.setText(String.valueOf(typedChar));
			if (nameCell) {
				resetEditorHorizontalOffset(text);
			}
			text.setCaretPosition(text.getDocument().getLength());
			selectAll = false;
		}
		if (caretAtEnd) {
			if (nameCell) {
				resetEditorHorizontalOffset(text);
			}
			text.setCaretPosition(text.getDocument().getLength());
		}
		if (e instanceof MouseEvent me && nameCell) {
			handleNameCellMouseEdit(row, column, text, me);
			selectAll = false;
		}
		if (selectAll) {
			text.selectAll();
		}
		if (nameCell && !mouseEditingNameCell) {
			resetEditorHorizontalOffset(text);
		}
		if (text instanceof ChangeAwareComponent changeAwareComponent) {
			changeAwareComponent.resetChange();
			// Clearing via Backspace changes the value during editor setup.  The
			// reset above is still needed for ordinary editor initialization, but
			// must not turn this explicit clear into a no-op on commit.
			if (clearTextOnStart) {
				changeAwareComponent.markChanged();
			}
		}
    }

	private void handleNameCellMouseEdit(int row, int column, JTextComponent text, MouseEvent me) {
		var bounds = text.getBounds();
		var cell = getCellRect(row, column, false);
		bounds.setFrame(cell.getX() + bounds.getX(), cell.getY() + bounds.getY(), bounds.getWidth(), bounds.getHeight());
		if (!bounds.contains(me.getPoint())) {
			return;
		}
		positionCaretAtMousePoint(text, me, bounds);
	}

    private void positionCaretAtMousePoint(final JTextComponent text, final MouseEvent me, final Rectangle cellBounds) {
    	if (text == null || me == null || cellBounds == null)
    		return;
    	final Rectangle visibleBefore = text.getVisibleRect();
    	final int scrollOffsetBefore = (text instanceof JTextField) ? ((JTextField)text).getScrollOffset() : -1;
    	SwingUtilities.invokeLater(new Runnable() {
    		public void run() {
    			try {
    				Point localPoint = SwingUtilities.convertPoint(CommonSpreadSheet.this, me.getPoint(), text);
    				int pos = text.viewToModel2D(localPoint);
    				if (pos >= 0) {
    					int caret = pos;
    					try {
    						caret = getWordStartPosition(text, pos);
    					} catch (BadLocationException ex) {
    						caret = pos;
    					}
    					text.setCaretPosition(caret);
     					if (visibleBefore != null) {
     						text.scrollRectToVisible(visibleBefore);
     					}
     					restoreEditorHorizontalPosition(text, visibleBefore, scrollOffsetBefore);
    				}
    			} catch (RuntimeException ex) {
    				// If mapping fails, leave the default caret position in place.
    			}
    		}
    	});
    }

    private int getWordStartPosition(JTextComponent text, int position) throws BadLocationException {
    	if (text == null)
    		return position;
    	String content = text.getText();
    	if (content == null || content.length() == 0)
    		return 0;
    	int bounded = Math.max(0, Math.min(position, content.length()));
    	if (bounded == content.length() && bounded > 0)
    		bounded--;
    	if (bounded < 0 || bounded >= content.length())
    		return Math.max(0, Math.min(position, content.length()));
    	char current = content.charAt(bounded);
    	if (Character.isWhitespace(current))
    		return bounded;
    	return Utilities.getWordStart(text, bounded);
    }

    protected boolean handleHierarchyNavigationKeyEvent(KeyEvent e) {
    	return false;
    }



    protected boolean editOnSelect=false;

	/**
	 * @return Returns the editOnSelect.
	 */
	public boolean isEditOnSelect() {
		return editOnSelect;
	}
	/**
	 * @param editOnSelect The editOnSelect to set.
	 */
	public void setEditOnSelect(boolean editOnSelect) {
		this.editOnSelect = editOnSelect;
	}

	// Explicit selection intent is distinct from presentation repairs such as
	// tableChanged/restoreSelectedRows, which may run after a command.
	private long selectionIntentRevision;
	private long deferredSelectionRestoreRevision;

	public final long selectionIntentRevision() {
		return selectionIntentRevision;
	}

	public final long beginDeferredSelectionRestore() {
		return ++deferredSelectionRestoreRevision;
	}

	public final boolean ownsDeferredSelectionRestore(long revision) {
		return deferredSelectionRestoreRevision == revision;
	}

	protected final void selectionIntentChanged() {
		++selectionIntentRevision;
	}

	public void changeSelection(int rowIndex, int columnIndex, boolean toggle,
			boolean extend) {
		changeSelection(rowIndex,columnIndex,toggle,extend,true);
	}
	public void changeSelection(int rowIndex, int columnIndex, boolean toggle,
			boolean extend,boolean forwards) {
		selectionIntentChanged();
		applyCellSelection(rowIndex, columnIndex, toggle, extend);
	}

	/** Reapply an admitted history snapshot without creating new user-selection intent. */
	public final void restoreActiveCellSelection(int row, int column) {
		restoreActiveCellSelection(row, column, false);
	}

	/** Preserve the task-cell row highlight, distinct from an explicit row-header selection. */
	public final void restoreActiveCellSelection(int row, int column, boolean wholeRowHighlight) {
		if (wholeRowHighlight) {
			if (!hasSelectionModel() || row < 0 || row >= getRowCount() || column < 0 || column >= getColumnCount()) return;
			restoreRowAndAllColumns(row);
			setRowHeaderSelectionActive(false);
			getSelection().setActiveCell(row, column);
		} else {
			applyCellSelection(row, column, false, false);
		}
	}

	private void applyCellSelection(int rowIndex, int columnIndex, boolean toggle, boolean extend) {
		headerColumnSelectionActive = false;
		rowHeaderSelectionActive = false;
		super.changeSelection(rowIndex,columnIndex,toggle,extend);
		if (hasSelectionModel()) {
			if (extend && !toggle && SpreadSheetCategories.taskSpreadsheetCategory.equals(getSpreadSheetCategory()))
				setTaskCellRangeActiveCell(rowIndex, columnIndex);
			else
				getSelection().setActiveCell(rowIndex, columnIndex);
		}
	}

	/** Starts editing the active task-table cell, preserving a cell click inside a whole-row selection. */
	public boolean editActiveCell() {
		if (isEditing() && editorComp != null) {
			// F2 edits the cell; it must not commit the typed value by restarting the editor.
			requestEditorFocus();
			positionEditorCaretToEnd();
			return true;
		}
		EditableCellTarget target = resolveEditableCellTarget();
		return target != null && editCellAt(target.row, target.column,
				new StartEditEvent(this, true, null, false, false));
	}



	/**
	 * A row update that spans several rows (a schedule refresh after a Gantt drawing is deleted, restored or
	 * moved, for example) is widened by the table to a whole-table change, which clears the selection and the
	 * active cell. The selection is put back on the same rows (found again by identity, so a reorder follows
	 * the rows to their new place) and the ribbon commands that depend on
	 * a selected task stay enabled.
	 */
	@Override
	public void tableChanged(javax.swing.event.TableModelEvent event) {
		// JTable already shifts selected rows on insertion. Replaying the selection
		// during outline expansion can select the newly visible children too.
		// A cache update is restored as a whole by beginProjectionUpdate's finisher.
		SelectionSnapshot snapshot = projectionUpdateInProgress || event == null
				|| event.getType() == javax.swing.event.TableModelEvent.INSERT
				|| event.getFirstRow() < 0 || getSelectedRowCount() == 0 ? null : captureSelection();
		int rowCount = snapshot == null ? 0 : getRowCount();
		super.tableChanged(event);
		// Rows are matched by what they showed before the update, never by position: an update that
		// reorders rows must not move the selection onto the task that took the old index.
		// On deletion, keep only surviving identities. On update, repair only a cleared selection.
		if (snapshot == null || !hasSelectionModel() || getRowCount() != rowCount
				|| (event.getType() == javax.swing.event.TableModelEvent.UPDATE && getSelectedRowCount() != 0))
			return;
		restoreSelection(snapshot);
	}

	/** The object a view row stands for (its node's task, resource, ...), or null when it cannot be told. */
	private Object rowIdentity(int viewRow) {
		Node node = getNodeAtViewRow(viewRow);
		if (node == null) return null;
		Object impl = node.getImpl();
		return impl != null ? impl : node;
	}

	public void clearSelection() {
		headerColumnSelectionActive = false;
		rowHeaderSelectionActive = false;
		super.clearSelection();
		if (hasSelectionModel())
			getSelection().clearActiveCell();
	}

	/** An explicit chart/table deselection, not a presentation repair. */
	public final void clearSelectionFromGesture() {
		selectionIntentChanged();
		clearSelection();
	}

	public void selectRowAndAllColumns(int row) {
		selectionIntentChanged();
		restoreRowAndAllColumns(row);
	}

	/** Reapply a presentation row selection without recording another user gesture. */
	public final void restoreRowAndAllColumns(int row) {
		headerColumnSelectionActive = false;
		rowHeaderSelectionActive = false;
		if (row < 0 || row >= getRowCount())
			return;
		if (!hasSelectionModel())
			return;
		SpreadSheetSelectionModel selection = getSelection();
		selectRows(selection, row, row);
		selectColumns(selection, 0, getColumnCount() - 1);
		selection.clearActiveCell();
		rowHeaderSelectionActive = true;
	}

	public void selectColumnAndAllRows(int column) {
		selectionIntentChanged();
		restoreColumnAndAllRows(column);
	}

	/** Reapply a presentation column selection without recording another user gesture. */
	public final void restoreColumnAndAllRows(int column) {
		rowHeaderSelectionActive = false;
		if (column < 0 || column >= getColumnCount())
			return;
		if (!hasSelectionModel())
			return;
		// JTable represents a complete-column selection as every row plus one
		// column.  Mark it before changing the Swing selection so listeners can
		// distinguish this presentation selection from a task-row selection.
		headerColumnSelectionActive = true;
		SpreadSheetSelectionModel selection = getSelection();
		selectColumns(selection, column, column);
		selectRows(selection, 0, getRowCount() - 1);
		selection.clearActiveCell();
	}

	public void selectEntireSpreadsheet() {
		selectionIntentChanged();
		headerColumnSelectionActive = false;
		rowHeaderSelectionActive = true;
		if (!hasSelectionModel())
			return;
		SpreadSheetSelectionModel selection = getSelection();
		selectRows(selection, 0, getRowCount() - 1);
		selectColumns(selection, 0, getColumnCount() - 1);
		selection.clearActiveCell();
	}

	public boolean isRowFullySelected(int row) {
		if (row < 0 || row >= getRowCount())
			return false;
		return getSelectionModel().isSelectedIndex(row)
			&& getSelectedRowCount() == 1
			&& getSelectedRow() == row
			&& getSelectedColumnCount() == getColumnCount();
	}

	public boolean isColumnFullySelected(int column) {
		if (column < 0 || column >= getColumnCount())
			return false;
		return headerColumnSelectionActive
			&& getColumnModel().getSelectionModel().isSelectedIndex(column)
			&& getSelectedColumnCount() == 1
			&& getSelectedRowCount() == getRowCount();
	}

	public boolean isHeaderColumnSelectionActive() {
		return headerColumnSelectionActive;
	}

	protected void setHeaderColumnSelectionActive(boolean active) {
		headerColumnSelectionActive = active;
	}

	public boolean isRowHeaderSelectionActive() {
		return rowHeaderSelectionActive;
	}

	/**
	 * Returns the view column that the table header should highlight.
	 *
	 * A normal task-cell click selects the complete row, so JTable's lead
	 * column is not the clicked column anymore (it normally collapses to zero).
	 * The selection model's active cell is the authoritative coordinate for
	 * that case.  An explicit column-header selection is the one case where
	 * JTable's selected column is authoritative.
	 *
	 * @return the active view column, or {@code -1} when no column header should
	 *         be highlighted
	 */
	public int getActiveHeaderColumn() {
		if (headerColumnSelectionActive)
			return getSelectedColumn();
		if (rowHeaderSelectionActive)
			return -1;
		if (hasSelectionModel()) {
			int activeColumn = getSelection().getActiveColumn();
			if (activeColumn >= 0 && activeColumn < getColumnCount())
				return activeColumn;
		}
		return -1;
	}

	/**
	 * Whether the header of a view column shows as selected. A plain click selects the complete
	 * row internally but highlights only the clicked column; a range of cells highlights every
	 * column it covers, as the row numbers do.
	 */
	public boolean isHeaderColumnHighlighted(int column) {
		if (getActiveHeaderColumn() == column)
			return true;
		return !headerColumnSelectionActive && !rowHeaderSelectionActive && hasSelectionModel()
			&& (getSelection().hasExplicitCellRange() || getSelectedColumnCount() < getColumnCount())
			&& isColumnSelected(column);
	}

	/** The view row whose number carries the outline: the active cell's row, or else the first selected row. */
	public int getActiveHeaderRow() {
		if (!headerColumnSelectionActive && !rowHeaderSelectionActive && hasSelectionModel()) {
			int activeRow = getSelection().getActiveRow();
			if (activeRow >= 0 && activeRow < getRowCount())
				return activeRow;
		}
		return getSelectedRow();
	}

	/**
	 * Resolves the view column belonging to the current cell.  A task-cell
	 * click selects the complete row, so JTable's selected-column lead is not a
	 * reliable current-cell coordinate in that state.  The active cell is the
	 * authoritative value; a single explicit column selection is the only safe
	 * fallback.  Ambiguous multi-column selections deliberately return -1
	 * instead of allowing the lead (often the rightmost column) to move the
	 * viewport or edit the wrong field.
	 */
	public int getCurrentViewColumn() {
		if (isEditing()) {
			int editingColumn = getEditingColumn();
			if (editingColumn >= 0 && editingColumn < getColumnCount())
				return editingColumn;
		}
		if (hasSelectionModel()) {
			int activeColumn = getSelection().getActiveColumn();
			if (activeColumn >= 0 && activeColumn < getColumnCount())
				return activeColumn;
		}
		if (getSelectedColumnCount() == 1) {
			int selectedColumn = getSelectedColumn();
			if (selectedColumn >= 0 && selectedColumn < getColumnCount())
				return selectedColumn;
		}
		// Ctrl+Space and a row-header click intentionally select every column,
		// but still leave one task row as the current row.  Keep the historical
		// first-cell fallback for that unambiguous one-row state; returning -1
		// here would make Shift+Space and Undo/Redo silently do nothing.
		if (getSelectedRowCount() == 1
				&& getSelectedColumnCount() == getColumnCount() && getColumnCount() > 0)
			return 0;
		return -1;
	}

	public void setRowHeaderSelectionActive(boolean active) {
		rowHeaderSelectionActive = active;
		if (active) {
			headerColumnSelectionActive = false;
		}
	}

	protected void clearHeaderColumnSelectionState() {
		headerColumnSelectionActive = false;
	}


	/**
	 * @return Returns the spreadSheetCategory.
	 */
	public String getSpreadSheetCategory() {
		return spreadSheetCategory;
	}
	/**
	 * @param spreadSheetCategory The spreadSheetCategory to set.
	 */
	public void setSpreadSheetCategory(String spreadSheetCategory) {
		this.spreadSheetCategory = spreadSheetCategory;
	}

	@SuppressWarnings("unchecked")
	public List<Field> getAvailableFields() {
		return SpreadSheetUtils.getFieldsForCategory(getSpreadSheetCategory());
	}

	protected void configureScrollPaneHeaders(JScrollPane scrollPane){
        if (scrollPane instanceof ScaledScrollPane)
        	scrollPane.setColumnHeaderView(((ScaledScrollPane)scrollPane).getTimeScaleComponent());
        else scrollPane.setColumnHeaderView(getTableHeader());
        JViewport vp=new JViewport();
        vp.setView(rowHeader);
        vp.setPreferredSize(rowHeader.getPreferredSize());
        scrollPane.setRowHeader(vp);
        corner=new SpreadSheetCorner(this);
        scrollPane.setCorner(JScrollPane.UPPER_LEFT_CORNER,corner);
	}

    protected void configureEnclosingScrollPane() {
    	super.configureEnclosingScrollPane();
     	Container p = getParent();
     	if (p instanceof JViewport) {
     		Container gp = p.getParent();
     		if (gp instanceof JScrollPane) {
     			JScrollPane scrollPane = (JScrollPane)gp;
     			JViewport viewport = scrollPane.getViewport();
     			if (viewport == null || viewport.getView() != this) return;
				FlatUiSupport.applyViewportSurface(viewport);

				 //fix the mouse wheel scroll but introduces a middle useless vertical scrollbar


     			configureScrollPaneHeaders(scrollPane);

     			Border border = scrollPane.getBorder();
     			if (border == null || border instanceof UIResource) {
     				scrollPane.setBorder(UIManager.getBorder("Table.scrollPaneBorder"));
     			}
     		}
     	}
     }

	public Node addNodeForImpl(Object impl) {
		return addNodeForImpl(impl,NodeModel.NORMAL);
	}
	public Node addNodeForImpl(Object impl,int eventType) {
		finishCurrentOperations();
        int row = getCurrentRow();
        if (row == -1)  { // fix for bug when inserting subproject and no selection
        	row = 0; // use 0th row if no selection
        	addRowSelectionInterval(0, 0);
        }
		Node current = getCurrentRowNode();
		Node newNode = NodeFactory.getInstance().createNode(impl);
        SpreadSheetModel model = getSpreadSheetModel();
        NodeModel nodeModel = model.getCache().getModel();
		nodeModel.addBefore(current,newNode,eventType);
        return newNode;
	}

	private boolean committingCellEditor;

	@Override
	public void editingStopped(javax.swing.event.ChangeEvent event) {
		boolean wasCommitting = committingCellEditor;
		committingCellEditor = true;
		try {
			super.editingStopped(event);
		} finally {
			committingCellEditor = wasCommitting;
		}
	}

    public void graphicNodesCompositeEvent(CompositeCacheEvent compositeEvent){
		if (isEditing() && !committingCellEditor){
    		int row=getEditingRow();
    		int col=getEditingColumn();
    		TableCellEditor editor=getCellEditor();
    		editor.cancelCellEditing();
    		editCellAt(row,col,new StartEditEvent(this, true, null, false, false));
    	}
    }

    private void restoreEditorHorizontalPosition(final JTextComponent text, final Rectangle visibleBefore, final int scrollOffsetBefore) {
    	if (text == null)
    		return;
    	if (visibleBefore != null)
    		text.scrollRectToVisible(visibleBefore);
    	if (text instanceof JTextField && scrollOffsetBefore >= 0)
    		((JTextField)text).setScrollOffset(scrollOffsetBefore);
    	SwingUtilities.invokeLater(new Runnable() {
    		public void run() {
    			if (visibleBefore != null)
    				text.scrollRectToVisible(visibleBefore);
    			if (text instanceof JTextField && scrollOffsetBefore >= 0)
    				((JTextField)text).setScrollOffset(scrollOffsetBefore);
    		}
    	});
    }




	public SpreadSheetRowHeader getRowHeader() {
		return rowHeader;
	}


	public SpreadSheetCorner getCorner() {
		return corner;
	}


/**
 * For minor spreadsheets that have fixed columns, make sure they are not modifiable
 * @return
 */
    public final boolean isCanModifyColumns() {
		return canModifyColumns && SpreadSheetUtils.getFieldsForCategory(getSpreadSheetCategory()) != null;
	}



	public final void setCanModifyColumns(boolean canModifyColumns) {
		this.canModifyColumns = canModifyColumns;
	}

	public boolean isHasColumnHeaderPopup() {
		return isCanModifyColumns();
	}

	public final boolean isCanSelectFieldArray() {
		return canSelectFieldArray;
	}


	public final void setCanSelectFieldArray(boolean canSelectFieldArray) {
		this.canSelectFieldArray = canSelectFieldArray;
	}

	public void resizeAndRepaintHeader() { // this is really abstract
	}

	protected Exception lastException;

	public final Exception getLastException() {
		return lastException;
	}

	protected void doPostExceptionTreatment() {

	}
	public void setValueAt(Object value, int row, int column) {
		writeCellValue(value, row, column, error -> Alert.error(error.getMessage(), this));
	}

	/** Writes through the table's model path; a refusal goes to {@code onError} instead of being shown now. */
	public boolean writeCellValue(Object value, int row, int column, java.util.function.Consumer<Exception> onError) {
		return reportCellWrite(() -> {
			super.setValueAt(value, row, column);
			return true;
		}, onError);
	}

	/** Records the editor's write error; a compound command can report it after its Undo unit ends. */
	public final boolean reportCellWrite(java.util.function.BooleanSupplier write,
			java.util.function.Consumer<Exception> reportError) {
		lastException = null;
		try {
			return write.getAsBoolean();
		} catch (Exception e) {
			lastException = e.getCause() instanceof Exception cause ? cause : e;
			reportError.accept(lastException);
			doPostExceptionTreatment();
			return false;
		}
	}

	public SearchContext createSearchContext() {
		SpreadSheetSearchContext ctx = new SpreadSheetSearchContext();
		return ctx;

	}

/**
 * Used by find dialog
 */
	public boolean findNext(SearchContext context) {
		SpreadSheetSearchContext ctx = (SpreadSheetSearchContext)context;

		int row = this.getCurrentRow();
		NodeModelCache currentCache = getCache();
		if (currentCache == null || currentCache.getSize() <= 0) {
			return false;
		}
		// make sure in bounds
		if (row < 0)
			row =0;
		if (row >= currentCache.getSize())
			row = currentCache.getSize() -1;

		ListIterator<?> i = currentCache.getIterator(row);
		if (ctx.getRow() != -1) { // after the first search, need to move ahead or back
			if (ctx.isForward())
				if (i.hasNext())
					i.next();
			else
				if (i.hasPrevious())
					i.previous();
		}

		boolean found = false;
		GraphicNode gnode = null;
		Object obj;
		Node node;
		while (ctx.isForward() ? i.hasNext() : i.hasPrevious()) {
			gnode=(GraphicNode)(ctx.isForward() ? i.next() : i.previous());
			if (gnode.isVoid())
				continue;
			node = gnode.getNode();
			obj = node.getImpl();
			if (ctx.matches(obj)) {
				found = true;
				break;
			}
		}
		if (found) {
			int r = currentCache.getRowAt(gnode);
			int col = getFieldArray().indexOf(ctx.getField())-1;
			this.changeSelection(r, col, false, false);
			ctx.setRow(r);
		}
		return found;
	}

	/**
	 * Used by the replace mode of the find dialog: replaces the search text in the text cells of
	 * the searched field. With {@code all} false only the current row is considered. Cells
	 * that are read-only or not text are left alone. Returns the number of cells changed.
	 */
	@Override
	public int replace(SearchContext context, String replacement, boolean all) {
		if (context == null || context.getField() == null || replacement == null)
			return 0;
		String search = context.getSearchValue();
		if (search == null || search.isEmpty())
			return 0;
		SheetCellResolver resolver = SheetCellResolver.of(this);
		if (resolver == null)
			return 0;
		finishCurrentOperations();
		int first = all ? 0 : getCurrentRow();
		int last = all ? getRowCount() - 1 : getCurrentRow();
		int replaced = ReplaceCellsCommand.execute(resolver, new ReplaceCellsCommand.Host() {
			@Override
			public boolean accepts(SheetCellResolver.Cell cell) {
				return context.matches(cell.node().getImpl()) && isCellEditable(cell.viewRow(), cell.viewColumn());
			}
		}, context.getField(), first, last, getRowCount(), search, replacement, context.isCaseSensitive());
		Exception failure = resolver.takeWriteError();
		if (failure != null)
			Alert.error(java.util.Objects.toString(failure.getMessage(), failure.toString()), this);
		return replaced;
	}

	public void selectObject(Object object) {
		int row = ((CommonSpreadSheetModel)getModel()).findObjectRow(object);
		if (row != -1) {
			finishCurrentOperations();
			int column = getCurrentViewColumn();
			changeSelection(row, column < 0 ? 0 : column, false, false);
		}

	}

	public void restoreWorkspace(WorkspaceSetting w, int context) {
		// this checks for invalid conditions and continues

		Workspace ws = (Workspace) w;
        // Resolve rows through the saved filter before resolving stable row identities or the viewport.
        if (getCache() instanceof ViewNodeModelCache view) view.restoreUserFilterState(ws.userFilterState);
		if (getRowCount() > ws.editingRow)
			setEditingRow(ws.editingRow);
		if (getColumnCount() > ws.editingColumn)
			setEditingColumn(ws.editingColumn);
		if (getRowCount() > ws.lastEditingRow)
			lastEditingRow = ws.lastEditingRow;
		clearWorkspaceSelection();
		boolean restoredStableSelection = restoreStableTaskSelection(ws);
		if (!restoredStableSelection)
			restoredStableSelection = restoreStableResourceSelection(ws);
		if (!restoredStableSelection)
			restoreLegacyRowSelection(ws.selectedRows);
		restoreWorkspaceColumns(ws);
		SpreadSheetFieldArray s = (SpreadSheetFieldArray) Dictionary.get(getSpreadSheetCategory(),ws.fieldArrayName);
		if (s != null)
			setFieldArray(s);
		restoreWorkspaceViewport(ws);
	}

	/** Re-resolves persisted resource identities after Resource View applies the saved sort. */
	public void restoreResourceWorkspaceAfterSort(WorkspaceSetting workspace) {
		if (!(workspace instanceof Workspace ws) || !(getModel() instanceof SpreadSheetModel model)
				|| model.getRowMultiple() != 1 || getCache() == null)
			return;
		// Do not reinterpret legacy row indexes on the sorted projection.
		if (ws.hasValidStableResourceSelection()) {
			clearWorkspaceSelection();
			restoreStableResourceSelection(ws);
			restoreWorkspaceColumns(ws);
		}
		if (ws.hasValidStableResourceScrollAnchor())
			restoreWorkspaceViewport(ws);
	}

	private void clearWorkspaceSelection() {
		clearSelection();
		if (rowHeader != null)
			rowHeader.clearSelection();
	}

	private void restoreWorkspaceColumns(Workspace ws) {
		if (ws.selectedColumns != null) {
			for (int i=0; i < ws.selectedColumns.length; i++) {
				try {
					addColumnSelectionInterval(ws.selectedColumns[i], ws.selectedColumns[i]);
				} catch (RuntimeException e) {
					// in case out of bounds
				}
			}
		}
	}

	private void restoreWorkspaceViewport(Workspace ws) {
		if (!(getParent() instanceof JViewport viewport) || ws.viewPosition == null)
			return;
		try {
			Point stablePosition = resolveStableScrollPosition(ws);
			if (stablePosition == null) {
				stablePosition = resolveStableResourceScrollPosition(ws);
				if (stablePosition != null && viewport.getExtentSize().height > 0) {
					int lastY = Math.max(0, viewport.getViewSize().height - viewport.getExtentSize().height);
					stablePosition.y = Math.min(stablePosition.y, lastY);
				}
			}
			viewport.setViewPosition(stablePosition == null ? ws.viewPosition : stablePosition);
		} catch (RuntimeException e) {
			logger.log(Level.FINE, "problem restoring viewport to point {0}", ws.viewPosition);
		}
	}


	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
        if (getCache() instanceof ViewNodeModelCache view) ws.userFilterState = view.captureUserFilterState();
		ws.editingRow = getEditingRow();
		ws.editingColumn = getEditingColumn();
		ws.lastEditingRow = lastEditingRow;
		int[] selectedRows = getSelectedRows();
		int[] selectedColumns = getSelectedColumns();
		ws.selectedRows = selectedRows == null ? null : selectedRows.clone();
		ws.selectedColumns = selectedColumns == null ? null : selectedColumns.clone();
		ws.fieldArrayName = getFieldArray().toString();
		captureStableTaskSelection(ws);
		captureStableResourceSelection(ws);
		Container p = getParent();
		if (p instanceof JViewport) {
			ws.viewPosition = new Point(((JViewport)p).getViewPosition());
			captureStableScrollAnchor(ws, ws.viewPosition);
			captureStableResourceScrollAnchor(ws, ws.viewPosition);
		}
		return ws;
	}

	private void restoreLegacyRowSelection(int[] rows) {
		// Legacy workspaces may contain row numbers outside the current projection; those are ignored.
		if (rows != null)
			restoreSelectedRows(rows);
	}

	private boolean restoreStableTaskSelection(Workspace ws) {
		if (!ws.hasValidStableTaskSelection())
			return false;
		if (!(getModel() instanceof SpreadSheetModel model) || model.getRowMultiple() != 1 || getCache() == null)
			return false;
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		int[] viewRows = new int[ws.selectedTaskIds.length];
		for (int index = 0; index < ws.selectedTaskIds.length; index++) {
			int modelRow = rowForWorkspaceTask(projection, ws.selectedProjectIds[index], ws.selectedTaskIds[index],
				ws.selectedOccurrences[index]);
			if (modelRow < 0)
				return true;
			viewRows[index] = convertRowIndexToView(modelRow);
			if (viewRows[index] < 0)
				return true;
		}
		restoreSelectedRows(viewRows);
		setHeaderColumnSelectionActive(ws.headerColumnSelectionActive);
		setRowHeaderSelectionActive(ws.rowHeaderSelectionActive);
		return true;
	}

	private boolean restoreStableResourceSelection(Workspace ws) {
		if (!ws.hasValidStableResourceSelection())
			return false;
		if (!(getModel() instanceof SpreadSheetModel model) || model.getRowMultiple() != 1 || getCache() == null)
			return false;
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		int[] viewRows = new int[ws.selectedResourceIds.length];
		for (int index = 0; index < ws.selectedResourceIds.length; index++) {
			int modelRow = rowForWorkspaceResource(projection, ws.selectedResourceIds[index]);
			if (modelRow < 0)
				return true;
			viewRows[index] = convertRowIndexToView(modelRow);
			if (viewRows[index] < 0)
				return true;
		}
		restoreSelectedRows(viewRows);
		setHeaderColumnSelectionActive(ws.headerColumnSelectionActive);
		setRowHeaderSelectionActive(ws.rowHeaderSelectionActive);
		return true;
	}

	private Point resolveStableResourceScrollPosition(Workspace ws) {
		if (!ws.hasValidStableResourceScrollAnchor() || !(getModel() instanceof SpreadSheetModel model)
				|| model.getRowMultiple() != 1 || getCache() == null)
			return null;
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		int modelRow = rowForWorkspaceResource(projection, ws.scrollAnchorResourceId);
		if (modelRow < 0)
			return null;
		int viewRow = convertRowIndexToView(modelRow);
		if (viewRow < 0)
			return null;
		Rectangle rowBounds = getCellRect(viewRow, 0, true);
		int offset = Math.min(ws.scrollAnchorResourceOffset, Math.max(0, rowBounds.height - 1));
		int x = ws.viewPosition == null ? 0 : Math.max(0, ws.viewPosition.x);
		return new Point(x, Math.max(0, rowBounds.y + offset));
	}

	private Point resolveStableScrollPosition(Workspace ws) {
		if (!ws.hasValidStableScrollAnchor() || !(getModel() instanceof SpreadSheetModel model)
				|| model.getRowMultiple() != 1 || getCache() == null)
			return null;
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		int modelRow = rowForWorkspaceTask(projection, ws.scrollAnchorProjectId, ws.scrollAnchorTaskId,
			ws.scrollAnchorOccurrence);
		if (modelRow < 0)
			return null;
		int viewRow = convertRowIndexToView(modelRow);
		if (viewRow < 0)
			return null;
		Rectangle rowBounds = getCellRect(viewRow, 0, true);
		int offset = Math.min(ws.scrollAnchorOffset, Math.max(0, rowBounds.height - 1));
		int x = ws.viewPosition == null ? 0 : Math.max(0, ws.viewPosition.x);
		return new Point(x, Math.max(0, rowBounds.y + offset));
	}

	private static int rowForWorkspaceTask(RevisionedProjectionIndex projection, long projectId, long taskId,
			int occurrence) {
		int match = -1;
		for (int row = 0; row < projection.size(); row++) {
			if (!(projection.keyAt(row) instanceof ProjectionRowKey.TaskRow taskRow))
				continue;
			ProjectTaskKey key = taskRow.taskKey();
			if (key.owningProjectId() == projectId && key.taskUniqueId() == taskId
					&& taskRow.occurrence() == occurrence) {
				if (match >= 0)
					return -1;
				match = row;
			}
		}
		return match;
	}

	private static int rowForWorkspaceResource(RevisionedProjectionIndex projection, long resourceId) {
		int match = -1;
		for (int row = 0; row < projection.size(); row++) {
			if (!(projection.keyAt(row) instanceof ProjectionRowKey.SyntheticRow syntheticRow))
				continue;
			Object implementation = syntheticRow.node().getImpl();
			if (!(implementation instanceof Resource resource) || resource.getUniqueId() != resourceId)
				continue;
			if (match >= 0)
				return -1;
			match = row;
		}
		return match;
	}

	private void captureStableResourceSelection(Workspace ws) {
		if (!(getModel() instanceof SpreadSheetModel model) || model.getRowMultiple() != 1 || getCache() == null)
			return;
		int[] viewRows = getSelectedRows();
		long[] resourceIds = new long[viewRows.length];
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		for (int index = 0; index < viewRows.length; index++) {
			int modelRow = convertRowIndexToModel(viewRows[index]);
			if (modelRow < 0 || modelRow >= projection.size())
				return;
			resourceIds[index] = workspaceResourceId(projection.keyAt(modelRow));
			if (resourceIds[index] <= 0L)
				return;
		}
		ws.selectedResourceIds = resourceIds;
		ws.stableResourceSelectionPresent = true;
		ws.headerColumnSelectionActive = isHeaderColumnSelectionActive();
		ws.rowHeaderSelectionActive = isRowHeaderSelectionActive();
	}

	private void captureStableResourceScrollAnchor(Workspace ws, Point viewPosition) {
		if (viewPosition == null || !(getModel() instanceof SpreadSheetModel model)
				|| model.getRowMultiple() != 1 || getCache() == null)
			return;
		int viewRow = rowAtPoint(new Point(0, viewPosition.y));
		if (viewRow < 0)
			return;
		int modelRow = convertRowIndexToModel(viewRow);
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		if (modelRow < 0 || modelRow >= projection.size())
			return;
		long resourceId = workspaceResourceId(projection.keyAt(modelRow));
		if (resourceId <= 0L)
			return;
		Rectangle rowBounds = getCellRect(viewRow, 0, true);
		ws.scrollAnchorResourceId = resourceId;
		ws.scrollAnchorResourceOffset = Math.max(0, viewPosition.y - rowBounds.y);
		ws.stableResourceScrollAnchorPresent = true;
	}

	private static long workspaceResourceId(ProjectionRowKey key) {
		if (!(key instanceof ProjectionRowKey.SyntheticRow syntheticRow))
			return -1L;
		Object implementation = syntheticRow.node().getImpl();
		return implementation instanceof Resource resource ? resource.getUniqueId() : -1L;
	}

	private void captureStableTaskSelection(Workspace ws) {
		if (!(getModel() instanceof SpreadSheetModel model) || model.getRowMultiple() != 1 || getCache() == null)
			return;
		int[] viewRows = getSelectedRows();
		long[] projectIds = new long[viewRows.length];
		long[] taskIds = new long[viewRows.length];
		int[] occurrences = new int[viewRows.length];
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		for (int index = 0; index < viewRows.length; index++) {
			int modelRow = convertRowIndexToModel(viewRows[index]);
			if (modelRow < 0 || modelRow >= projection.size()
					|| !(projection.keyAt(modelRow) instanceof ProjectionRowKey.TaskRow taskRow))
				return;
			projectIds[index] = taskRow.taskKey().owningProjectId();
			taskIds[index] = taskRow.taskKey().taskUniqueId();
			if (projectIds[index] <= 0L || taskIds[index] <= 0L)
				return;
			occurrences[index] = taskRow.occurrence();
		}
		ws.selectedProjectIds = projectIds;
		ws.selectedTaskIds = taskIds;
		ws.selectedOccurrences = occurrences;
		ws.stableTaskSelectionPresent = true;
		ws.headerColumnSelectionActive = isHeaderColumnSelectionActive();
		ws.rowHeaderSelectionActive = isRowHeaderSelectionActive();
	}

	private void captureStableScrollAnchor(Workspace ws, Point viewPosition) {
		if (viewPosition == null || !(getModel() instanceof SpreadSheetModel model)
				|| model.getRowMultiple() != 1 || getCache() == null)
			return;
		int viewRow = rowAtPoint(new Point(0, viewPosition.y));
		if (viewRow < 0)
			return;
		int modelRow = convertRowIndexToModel(viewRow);
		RevisionedProjectionIndex projection = getCache().getVisibleNodes().getProjectionIndex();
		if (modelRow < 0 || modelRow >= projection.size()
				|| !(projection.keyAt(modelRow) instanceof ProjectionRowKey.TaskRow taskRow))
			return;
		if (taskRow.taskKey().owningProjectId() <= 0L || taskRow.taskKey().taskUniqueId() <= 0L)
			return;
		Rectangle rowBounds = getCellRect(viewRow, 0, true);
		ws.scrollAnchorProjectId = taskRow.taskKey().owningProjectId();
		ws.scrollAnchorTaskId = taskRow.taskKey().taskUniqueId();
		ws.scrollAnchorOccurrence = taskRow.occurrence();
		ws.scrollAnchorOffset = Math.max(0, viewPosition.y - rowBounds.y);
		ws.stableScrollAnchorPresent = true;
	}

	public static class Workspace implements WorkspaceSetting {
		private static final long serialVersionUID = -847570793053006783L;
		int editingRow;
		int editingColumn;
		int lastEditingRow;
		int[] selectedRows=null;
		int[] selectedColumns=null;
		String fieldArrayName;
        String[] userFilterState;
		Point viewPosition = null;
		int workspaceVersion = 2;
		boolean stableTaskSelectionPresent;
		long[] selectedProjectIds;
		long[] selectedTaskIds;
		int[] selectedOccurrences;
		boolean headerColumnSelectionActive;
		boolean rowHeaderSelectionActive;
		boolean stableScrollAnchorPresent;
		long scrollAnchorProjectId;
		long scrollAnchorTaskId;
		int scrollAnchorOccurrence;
		int scrollAnchorOffset;
		boolean stableResourceSelectionPresent;
		long[] selectedResourceIds;
		boolean stableResourceScrollAnchorPresent;
		long scrollAnchorResourceId;
		int scrollAnchorResourceOffset;

		boolean hasValidStableTaskSelection() {
			if (workspaceVersion != 2 || !stableTaskSelectionPresent || selectedProjectIds == null
					|| selectedTaskIds == null || selectedOccurrences == null
					|| selectedProjectIds.length != selectedTaskIds.length
					|| selectedProjectIds.length != selectedOccurrences.length)
				return false;
			for (int index = 0; index < selectedProjectIds.length; index++) {
				if (selectedProjectIds[index] <= 0L || selectedTaskIds[index] <= 0L
						|| selectedOccurrences[index] < 0)
					return false;
			}
			return true;
		}

		boolean hasValidStableScrollAnchor() {
			return workspaceVersion == 2 && stableScrollAnchorPresent
					&& scrollAnchorProjectId > 0L && scrollAnchorTaskId > 0L
					&& scrollAnchorOccurrence >= 0 && scrollAnchorOffset >= 0;
		}

		boolean hasValidStableResourceSelection() {
			if (workspaceVersion != 2 || !stableResourceSelectionPresent || selectedResourceIds == null)
				return false;
			for (long resourceId : selectedResourceIds) {
				if (resourceId <= 0L)
					return false;
			}
			return true;
		}

		boolean hasValidStableResourceScrollAnchor() {
			return workspaceVersion == 2 && stableResourceScrollAnchorPresent
					&& scrollAnchorResourceId > 0L && scrollAnchorResourceOffset >= 0;
		}

		public boolean isStableResourceSelectionPresent() {
			return stableResourceSelectionPresent;
		}

		public void setStableResourceSelectionPresent(boolean present) {
			stableResourceSelectionPresent = present;
		}

		public long[] getSelectedResourceIds() {
			return selectedResourceIds == null ? null : selectedResourceIds.clone();
		}

		public void setSelectedResourceIds(long[] selectedResourceIds) {
			this.selectedResourceIds = selectedResourceIds == null ? null : selectedResourceIds.clone();
		}

		public boolean isStableResourceScrollAnchorPresent() {
			return stableResourceScrollAnchorPresent;
		}

		public void setStableResourceScrollAnchorPresent(boolean present) {
			stableResourceScrollAnchorPresent = present;
		}

		public long getScrollAnchorResourceId() {
			return scrollAnchorResourceId;
		}

		public void setScrollAnchorResourceId(long value) {
			scrollAnchorResourceId = value;
		}

		public int getScrollAnchorResourceOffset() {
			return scrollAnchorResourceOffset;
		}

		public void setScrollAnchorResourceOffset(int value) {
			scrollAnchorResourceOffset = value;
		}

		public int getWorkspaceVersion() {
			return workspaceVersion;
		}

		public void setWorkspaceVersion(int workspaceVersion) {
			this.workspaceVersion = workspaceVersion;
		}

		public long[] getSelectedProjectIds() {
			return selectedProjectIds == null ? null : selectedProjectIds.clone();
		}

		public void setSelectedProjectIds(long[] selectedProjectIds) {
			this.selectedProjectIds = selectedProjectIds == null ? null : selectedProjectIds.clone();
		}

		public long[] getSelectedTaskIds() {
			return selectedTaskIds == null ? null : selectedTaskIds.clone();
		}

		public void setSelectedTaskIds(long[] selectedTaskIds) {
			this.selectedTaskIds = selectedTaskIds == null ? null : selectedTaskIds.clone();
		}

		public int[] getSelectedOccurrences() {
			return selectedOccurrences == null ? null : selectedOccurrences.clone();
		}

		public void setSelectedOccurrences(int[] selectedOccurrences) {
			this.selectedOccurrences = selectedOccurrences == null ? null : selectedOccurrences.clone();
		}

		public boolean isStableTaskSelectionPresent() {
			return stableTaskSelectionPresent;
		}

		public void setStableTaskSelectionPresent(boolean present) {
			stableTaskSelectionPresent = present;
		}

		public boolean isHeaderColumnSelectionActive() {
			return headerColumnSelectionActive;
		}

		public void setHeaderColumnSelectionActive(boolean active) {
			headerColumnSelectionActive = active;
		}

		public boolean isRowHeaderSelectionActive() {
			return rowHeaderSelectionActive;
		}

		public void setRowHeaderSelectionActive(boolean active) {
			rowHeaderSelectionActive = active;
		}

		public boolean isStableScrollAnchorPresent() {
			return stableScrollAnchorPresent;
		}

		public void setStableScrollAnchorPresent(boolean present) {
			stableScrollAnchorPresent = present;
		}

		public long getScrollAnchorProjectId() {
			return scrollAnchorProjectId;
		}

		public void setScrollAnchorProjectId(long value) {
			scrollAnchorProjectId = value;
		}

		public long getScrollAnchorTaskId() {
			return scrollAnchorTaskId;
		}

		public void setScrollAnchorTaskId(long value) {
			scrollAnchorTaskId = value;
		}

		public int getScrollAnchorOccurrence() {
			return scrollAnchorOccurrence;
		}

		public void setScrollAnchorOccurrence(int value) {
			scrollAnchorOccurrence = value;
		}

		public int getScrollAnchorOffset() {
			return scrollAnchorOffset;
		}

		public void setScrollAnchorOffset(int value) {
			scrollAnchorOffset = value;
		}

		public final int getEditingColumn() {
			return editingColumn;
		}

		public final void setEditingColumn(int editingColumn) {
			this.editingColumn = editingColumn;
		}

		public final int getEditingRow() {
			return editingRow;
		}

		public final void setEditingRow(int editingRow) {
			this.editingRow = editingRow;
		}

		public final String getFieldArrayName() {
			return fieldArrayName;
		}

		public final void setFieldArrayName(String fieldArrayName) {
			this.fieldArrayName = fieldArrayName;
		}

		public final int getLastEditingRow() {
			return lastEditingRow;
		}

		public final void setLastEditingRow(int lastEditingRow) {
			this.lastEditingRow = lastEditingRow;
		}

		public final int[] getSelectedColumns() {
			return selectedColumns;
		}

		public final void setSelectedColumns(int[] selectedColumns) {
			this.selectedColumns = selectedColumns;
		}

		public final int[] getSelectedRows() {
			return selectedRows;
		}

		public final void setSelectedRows(int[] selectedRows) {
			this.selectedRows = selectedRows;
		}

		public Point getViewPosition() {
			return viewPosition == null ? null : new Point(viewPosition);
		}

		public void setViewPosition(Point viewPosition) {
			this.viewPosition = viewPosition == null ? null : new Point(viewPosition);
		}
	}




}
