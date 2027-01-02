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
package com.microproject.ui.view.spreadsheet;

import java.util.function.Function;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.undo.AbstractUndoableEdit;

import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.command.TaskFieldEditIntent;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.association.InvalidAssociationException;
import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.view.configuration.CellStyle;
import com.microproject.node.Node;
import com.microproject.node.ProjectSummaryRow;
import com.microproject.node.model.NodeModel;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Task;
import com.microproject.model.task.Project;
import com.microproject.util.ClassUtils;

import org.netbeans.swing.outline.OutlineModel;
import org.netbeans.swing.outline.RowModel;

/**
 * 
 */
public class SpreadSheetModel extends CommonSpreadSheetModel implements OutlineModel, RowModel {
	private static final long serialVersionUID = 5472118670833654418L;

	protected boolean readOnly;
	private transient TaskFieldEditOutcomeHandler taskFieldEditOutcomeHandler;
	private transient TaskCommandGateway.DependencyCellEdit dependencyCellCommit;
	private transient Runnable committedValueListener;
	private transient Project resourceHistoryOwner;
	private transient boolean resourceIdentityEditorCommit;

	/** The Resource Sheet binds its exact document; a shared pool is not a document owner. */
	public void bindResourceHistoryOwner(Project owner) { resourceHistoryOwner = owner; }

	/** The one live cell commit, not a grouped paste, fill or clear. */
	void withResourceIdentityEditorCommit(Runnable commit) {
		boolean previous = resourceIdentityEditorCommit;
		resourceIdentityEditorCommit = resourceHistoryOwner != null;
		try { commit.run(); }
		finally { resourceIdentityEditorCommit = previous; }
	}


	private transient java.util.function.Function<Task, Runnable> durationFeedback;

	/** Observe one interactive write without participating in the command or its history. */
	public void setDurationFeedback(java.util.function.Function<Task, Runnable> feedback) {
		durationFeedback = feedback;
	}
	private static final String DEPENDENCY_TYPE_FIELD_ID = "Field.dependencyType";
	private static final String DEPENDENCY_LAG_FIELD_ID = "Field.lag";
	/**
	 * 
	 */
	public SpreadSheetModel(NodeModelCache cache, SpreadSheetColumnModel colModel, CellStyle cellStyle, Function<Object, String> actionList) {
		super(cache, colModel, cellStyle, actionList);
	}

	public void setTaskFieldEditOutcomeHandler(TaskFieldEditOutcomeHandler handler) {
		taskFieldEditOutcomeHandler = handler;
	}

	/** Runs after a cell value was committed; for sheets whose rows have no dirty-tracking owner of their own. */
	public void setCommittedValueListener(Runnable listener) {
		committedValueListener = listener;
	}

	public interface TaskFieldEditOutcomeHandler {
		TaskFieldEditOutcomeContext capture();
		void publish(TaskCommandResult result, Task task, TaskFieldEditOutcomeContext context);
	}

	public record TaskFieldEditOutcomeContext(List<Long> selectedTaskIds) {
		public TaskFieldEditOutcomeContext {
			selectedTaskIds = selectedTaskIds == null ? List.of() : List.copyOf(selectedTaskIds);
		}
	}


	public int getColumnCount() {
		return colModel.getFieldColumnCount();
	}

	public Field getFieldInColumn(int col) {
		return SpreadSheetUtils.getFieldInColumn(col,colModel);
	}

	public Field getFieldInViewColumn(int viewColumn) {
		return colModel.getFieldInViewColumn(viewColumn);
	}

	/** Model column of a field (the index {@link #getFieldInColumn} takes), or -1 when it is not in the sheet. */
	public int getModelColumnForField(Field field) {
		return findFieldColumn(field);
	}

	public int getModelColumnForViewColumn(int viewColumn) {
		return colModel.getModelColumnForViewColumn(viewColumn);
	}

	@Override
	public String getColumnName(int col) {
		if (col == 0) {
			return "";
		}
		return getFieldInColumn(col).getName();
	}

	@Override
	public Class<?> getColumnClass(int col) {
		return getFieldInColumn(col).getDisplayType();
	}

	public Object getValueAt(int row, int col) {
		if (col > 0 && col < getColumnCount() && row >= 0 && row < getRowCount()) {
			var field = getFieldInColumn(col);
			if (field != null && ("Field.ccpmCompetingTasks".equals(field.getId())
					|| "Field.ccpmResourcePredecessors".equals(field.getId()))) {
				var node = getNodeForDisplayRow(row);
				if (node != null && node.getImpl() instanceof com.microproject.model.task.Task task
						&& com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(task.getProject())) {
					var data = com.microproject.schedule.ccpm.CriticalChainManagementSnapshot.rowFor(task);
					var ids = "Field.ccpmCompetingTasks".equals(field.getId()) ? data.competingTaskIds() : data.resourcePredecessorIds();
					return ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", "));
				}
			}
		}
		return SpreadSheetUtils.getValueAt(row,col,getRowMultiple(),cache,colModel,fieldContext);
	}

	/** Returns the stable domain node behind a model row in the visible projection. */
	public Node getNodeForDisplayRow(int row) {
		return getNodeInRow(row);
	}

	public void setValueAt(Object value, int row, int col) {
		writeValueAt(value, row, col, null);
	}

	void withDependencyCellCommit(TaskCommandGateway.DependencyCellEdit edit, Runnable commit) {
		var previous = dependencyCellCommit;
		dependencyCellCommit = edit;
		try {
			commit.run();
		} finally {
			dependencyCellCommit = previous;
		}
	}

	boolean writeValueAt(Object value, int row, int col, Consumer<NodeModel.RowMaterialization> onMaterialized) {
		var dependencyEdit = dependencyCellCommit;
		boolean resourceIdentityCommit = resourceIdentityEditorCommit;
		resourceIdentityEditorCommit = false;
		dependencyCellCommit = null; // only the model write from this one editor event
		if (isReadOnly() || row < 0 || row >= getRowCount() || col <= 0 || col >= getColumnCount())
			return false;
		Field field=getFieldInColumn(col);
		if (dependencyEdit != null && !dependencyEdit.matchesCell(getNodeInRow(row), field))
			throw new IllegalStateException("Task dependency editor target changed");
		Object oldValue = getValueAt(row, col);
		if (oldValue == null && "".equals(value))
			return false;
		value = toFieldValue(field, value);

		Node rowNode = getNodeInRow(row);
		TaskWrite taskWrite = null;
		if (!(rowNode instanceof ProjectSummaryRow) && !rowNode.isVoid() && rowNode.getImpl() instanceof Task) {
			var projection = getCache().getVisibleNodes().getProjectionIndex();
			if (getRowMultiple() != 1 || row >= projection.size()
					|| !(projection.keyAt(row) instanceof ProjectionRowKey.TaskRow))
				throw new IllegalStateException("Task field edit requires a durable projected task identity");
			ProjectionRowKey.TaskRow taskRow = (ProjectionRowKey.TaskRow) projection.keyAt(row);
			TaskFieldEditIntent intent = new TaskFieldEditIntent(taskRow.taskKey(), taskRow.occurrence(),
				projection.topologyRevision(), field, oldValue, value);
			taskWrite = () -> dependencyEdit == null ? TaskCommandGateway.execute(this, intent, this)
				: TaskCommandGateway.executeDependencyCellEdit(this, intent, this, dependencyEdit);
		}
		return writeResolved(rowNode, row, field, value, taskWrite, onMaterialized, resourceIdentityCommit);
	}

	/**
	 * Checks that {@link #setValueAt} would accept the value, without writing it. This is a separate path from
	 * the write dispatch, not a mode of it: it only parses and range-checks the value against the field, so it
	 * cannot materialize a void row, rename a project or post an Undo edit. A rejected value throws as the
	 * write would; the paste rounding rule applies.
	 */
	public void validateValueAt(Object value, int row, int col) {
		if (isReadOnly()) return;
		if (row < 0 || row >= getRowCount() || col <= 0 || col >= getColumnCount()) return;
		Field field = getFieldInColumn(col);
		if (getValueAt(row, col) == null && "".equals(value))
			return;
		try {
			if (field.isBoolean() && value instanceof String text)
				value = field.parseYesNo(text);
			field.validateValue(field.hasDynamicSelect() ? choiceTarget(getNodeInRow(row)) : getObjectInRow(row), value, validationContext(true));
			TaskCommandGateway.validateResourceNames(getNodeInRow(row), field, value);
		} catch (FieldParseException e) {
			throw new RuntimeException(e);
		}
	}

	/** The object whose document supplies a field's choices: that of the row, or for a blank row the sheet's document. */
	Object choiceTarget(Node node) {
		return node == null ? null : node.isVoid() ? getCache().getModel().getDataFactory() : node.getImpl();
	}

	/** Checks that the field accepts an empty value (a clear), without writing anything. */
	public void validateClear(Field field) throws FieldParseException {
		field.validateValue("", validationContext(false));
	}

	/** A private copy of the sheet's field context, so validation never touches the shared one. */
	private FieldContext validationContext(boolean round) {
		FieldContext context = fieldContext == null ? new FieldContext() : fieldContext.copy();
		context.setRound(round);
		return context;
	}

	/** Runs the task-kind write of one dispatch: a projected-row edit or a resolved-node edit. */
	@FunctionalInterface
	private interface TaskWrite {
		TaskCommandResult run() throws FieldParseException;
	}

	/** Clears one field of a node resolved before a multi-cell clear began; see {@link #setValueForNode}. */
	public void clearValueForNode(Node node, Field field) {
		writeForNode(node, field, toFieldValue(field, ""));
	}

	/**
	 * Writes one field of a node resolved before a multi-cell write (clear or paste) began. An earlier write in
	 * the same operation can hide or re-sort rows, so the write goes to the node and never to a re-read row
	 * (#1898, #2057). A void row has no node to write to until a row-addressed write materializes it.
	 */
	public void setValueForNode(Node node, Field field, Object value) {
		writeForNode(node, field, toFieldValue(field, value));
	}

	boolean writeEditableValueForNode(Node node, Field field, Object value) {
		return isCellEditableForNode(node, field) && writeForNode(node, field, toFieldValue(field, value));
	}

	private boolean writeForNode(Node node, Field field, Object value) {
		if (isReadOnly() || node == null || field == null)
			return false;
		if ("".equals(value) && !(node instanceof ProjectSummaryRow) && !node.isVoid()
				&& field.getValue(node, getCache().getWalkersModel(), fieldContext) == null)
			return false; // nothing to write: an empty value over an empty cell, as setValueAt skips it
		TaskWrite taskWrite = null;
		if (!(node instanceof ProjectSummaryRow) && !node.isVoid() && node.getImpl() instanceof Task)
			taskWrite = () -> TaskCommandGateway.executeOnResolvedTask(this, node, field, value, this);
		return writeResolved(node, -1, field, value, taskWrite, null, false);
	}

	/** A Yes/No cell commits its displayed text (list, typing, paste): one conversion, here. */
	private static Object toFieldValue(Field field, Object value) {
		if (field.isBoolean() && value instanceof String text) {
			try {
				return field.parseYesNo(text);
			} catch (FieldParseException e) {
				throw new RuntimeException(e);
			}
		}
		return value;
	}

	/**
	 * The single write dispatch behind {@link #setValueAt} and {@link #setValueForNode}: both resolve the
	 * node and then hand it here, so every row kind (project summary row, void row, task, dependency, other)
	 * is written the same way on both paths. {@code row} is the model row of a row-addressed write, or -1
	 * when the node was resolved ahead of time (a void row is then only materialized by a row-addressed write).
	 */
	private boolean writeResolved(Node rowNode, int row, Field field, Object value, TaskWrite taskWrite,
			Consumer<NodeModel.RowMaterialization> onMaterialized, boolean resourceIdentityCommit) {
		if (rowNode instanceof ProjectSummaryRow && rowNode.getImpl() instanceof Project project) {
			var editSupport = getCache().getModel().getUndoableEditSupport();
			if (project.isReadOnly() || editSupport == null || !"Field.name".equals(field.getId())
					|| !(value instanceof String newName))
				return false;
			String previousName = project.getName();
			if (java.util.Objects.equals(previousName, newName) || newName.isEmpty())
				return false;
			setProjectName(project, newName);
			editSupport.postEdit(new AbstractUndoableEdit() {
				private static final long serialVersionUID = 1L;
				@Override public void undo() { super.undo(); setProjectName(project, previousName); }
				@Override public void redo() { super.redo(); setProjectName(project, newName); }
				@Override public String getPresentationName() { return "Rename Project"; }
			});
			if (committedValueListener != null)
				committedValueListener.run();
			return true;
		}

		boolean written = true;
		try {
			if (rowNode.isVoid()) {
				if (value == null) { // null means parse error, so generate error here
					getCache().getModel().setFieldValue(field, rowNode, this, value, fieldContext, NodeModel.NORMAL);
				} else if ("".equals(value) && row < 0) {
					return false; // nothing to clear in a void row
				} else if (row >= 0) {
					LinkedList<Node> previousNodes = getPreviousVisibleNodesFromRow(row);
					if (previousNodes!=null){
						Node nextSibling=getNextNonVoidSiblingFromRow(row);
						if(nextSibling!=null&&nextSibling.getParent()==previousNodes.getFirst()) previousNodes=null;
					}
					NodeModel nodeModel = getCache().getModel();
					if (onMaterialized == null) {
						nodeModel.replaceImplAndSetFieldValue(rowNode, previousNodes, field, this, value, fieldContext, NodeModel.NORMAL);
					} else {
						onMaterialized.accept(nodeModel.materializeAndSetFieldValue(rowNode, previousNodes, field,
							this, value, fieldContext, NodeModel.NORMAL));
					}
				} else {
					return false;
				}
			} else if (rowNode.getImpl() instanceof Task task && taskWrite != null) {
				TaskFieldEditOutcomeHandler outcomeHandler = taskFieldEditOutcomeHandler;
				TaskFieldEditOutcomeContext outcomeContext = outcomeHandler == null ? null : outcomeHandler.capture();
				Runnable feedback = durationFeedback == null ? null
					: durationFeedback.apply(row >= 0 && "Field.duration".equals(field.getId()) ? task : null);
				TaskCommandResult result = taskWrite.run();
				if (outcomeHandler != null)
					outcomeHandler.publish(result, task, outcomeContext);
				if (result.status() != TaskCommandResult.Status.CHANGED
						&& result.status() != TaskCommandResult.Status.NO_CHANGE)
					throw new IllegalStateException("Task field edit rejected: " + result.reason());
				written = result.status() == TaskCommandResult.Status.CHANGED;
				if (written && feedback != null)
					feedback.run();
			} else if (rowNode.getImpl() instanceof Dependency dependency && !"".equals(value)) {
				// dependencies need specific handling at least for undo; an empty value is a clear and
				// goes through the field parser like any other cell
				DependencyService dependencyService = DependencyService.getInstance();
				try {
					long lag = getDependencyLag(field, value, dependency);
					int type = getDependencyType(field, value, dependency);
					dependencyService.setFields(dependency, lag, type, this);
				} catch (InvalidAssociationException e1) {
					throw new RuntimeException(e1);
				}
			} else if (resourceIdentityCommit && resourceHistoryOwner != null
					&& com.microproject.model.resource.ResourceNameCommand.requiresDocumentHistory(rowNode, field)) {
				com.microproject.model.resource.ResourceNameCommand.edit(resourceHistoryOwner, getCache().getModel(),
					rowNode, field, this, value, fieldContext);
			} else {
				getCache().getModel().setFieldValue(field, rowNode, this, value, fieldContext, NodeModel.NORMAL);
			}
		} catch (FieldParseException e) {
			throw new RuntimeException(e); // exceptions will be treated by the spreadsheet, not the model, because there is a popup.  Because this method doesn't have an exception, a runtime exception will be caught by the spreadsheet
		}
		if (committedValueListener != null)
			committedValueListener.run();
		return written;
	}

	private static void setProjectName(Project project, String name) {
		project.setName(name);
		project.setDirty(true);
	}

	static long getDependencyLag(Field editedField, Object value, Dependency dependency) {
		if (editedField != null && DEPENDENCY_LAG_FIELD_ID.equals(editedField.getId())) {
			return ((Duration) value).getEncodedMillis();
		}
		return dependency.getLag();
	}

	static int getDependencyType(Field editedField, Object value, Dependency dependency) {
		if (editedField != null && DEPENDENCY_TYPE_FIELD_ID.equals(editedField.getId())) {
			Integer parsedType = DependencyType.mapStringToValue((String) value);
			if (parsedType == null) {
				throw new IllegalArgumentException("Invalid dependency type: " + value);
			}
			return parsedType.intValue();
		}
		return dependency.getDependencyType();
	}

	public boolean isRowEditable(int row) {
		if (isReadOnly()) return false;
		NodeModel nodeModel=getCache().getModel();
		Node node = getNodeInRow(row);
		if (node.isVoid())
			return true;
		return !ClassUtils.isObjectReadOnly(node.getImpl());
	}
	
	public boolean isCellEditable(int row, int col) {
		return !isReadOnly() && row >= 0 && row < getRowCount() && col > 0 && col < getColumnCount()
			&& isCellEditableForNode(getNodeInRow(row), getFieldInColumn(col));
	}

	boolean isCellEditableForNode(Node node, Field field) {
		if (isReadOnly() || node == null || field == null || field.getLookupTypes() != null)
			return false;
		if (node instanceof ProjectSummaryRow && node.getImpl() instanceof Project project)
			return !project.isReadOnly() && "Field.name".equals(field.getId());
		NodeModel nodeModel=getCache().getModel();
		
		if (node.isVoid()&&!(nodeModel.isLocal()||nodeModel.isMaster())&&"Field.userRole".equals(field.getId()))
			return false;

		if (node.isVoid())
			return true;
		return !field.isReadOnly(node, getCache().getWalkersModel(), fieldContext);
	}

	private int findFieldColumn(Field field) {
		return colModel.findFieldColumn(field);
	}

	public boolean isReadOnly() {
		return readOnly;
	}

	public void setReadOnly(boolean readOnly) {
		this.readOnly = readOnly;
	}

}

