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
package com.microproject.ui.dialog;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import javax.swing.JLabel;
import javax.swing.table.TableCellRenderer;
import javax.swing.tree.TreeNode;

import com.microproject.association.AssociationList;
import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyNodeModelDataFactory;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.util.Alert;

/** Shared dependency table behavior for the predecessor and successor views. */
final class TaskDependencySpreadsheet extends SpreadSheet {
	enum Direction {
		PREDECESSORS(true, "Field.predecessorName", "View.TaskInformation.Predecessors",
				"Spreadsheet.Dependency.predecessors"),
		SUCCESSORS(false, "Field.successorName", "View.TaskInformation.Successors",
				"Spreadsheet.Dependency.successors");

		private final boolean predecessors;
		private final String fieldId;
		private final String viewId;
		private final String fieldsId;

		boolean isPredecessors() {
			return predecessors;
		}

		String labelKey() {
			return fieldsId;
		}

		Direction(boolean predecessors, String fieldId, String viewId, String fieldsId) {
			this.predecessors = predecessors;
			this.fieldId = fieldId;
			this.viewId = viewId;
			this.fieldsId = fieldsId;
		}
	}

	private final TaskInformationDialog dialog;
	private final Direction direction;
	private final Field clickField;
	private Task displayedTask;

	private TaskDependencySpreadsheet(TaskInformationDialog dialog, Direction direction) {
		this.dialog = dialog;
		this.direction = direction;
		clickField = Configuration.getFieldFromId(direction.fieldId);
	}

	static TaskDependencySpreadsheet create(TaskInformationDialog dialog, Direction direction, Task task) {
		TaskDependencySpreadsheet sheet = new TaskDependencySpreadsheet(dialog, direction);
		sheet.displayedTask = task;
		sheet.setSpreadSheetCategory(TaskInformationDialog.DEPENDENCY_SPREADSHEET);
		sheet.setCanModifyColumns(false);
		sheet.setCanSelectFieldArray(false);
		sheet.setActions(new String[] { MenuActionConstants.ACTION_DELETE });
		SpreadSheetUtils.createCollectionSpreadSheet(sheet, assignments(task, direction),
				 direction.viewId, TaskInformationDialog.DEPENDENCY_SPREADSHEET, direction.fieldsId,
				 direction.predecessors, new DependencyNodeModelDataFactory(task == null ? null : task.getProject()), 0);
		return sheet;
	}

	static void update(TaskDependencySpreadsheet sheet, Task task, Direction direction) {
		if (sheet != null) {
			sheet.displayedTask = task;
			SpreadSheetUtils.updateCollectionSpreadSheet(sheet, assignments(task, direction),
					new DependencyNodeModelDataFactory(task == null ? null : task.getProject()), 0);
		}
	}

	private static AssociationList assignments(Task task, Direction direction) {
		if (task == null)
			return new AssociationList();
		return direction.predecessors ? task.getPredecessorList() : task.getSuccessorList();
	}

	@Override
	protected Runnable captureConfirmedRowDeletion(List<Node> rows) {
		if (rows.size() < 2)
			return super.captureConfirmedRowDeletion(rows);
		Runnable deletion = ProjectMutationState.coordinated(() -> captureLocalDeletion(rows));
		return deletion == null ? super.captureConfirmedRowDeletion(rows) : deletion;
	}

	private Runnable captureLocalDeletion(List<Node> rows) {
		if (!(displayedTask instanceof NormalTask owner) || owner.getProject() == null)
			return null;
		Project project = owner.getProject();
		var localTasks = ordinaryLocalTasks(project);
		if (localTasks == null || owner.isReadOnly())
			return null;
		if (!editableLocalTask(project, localTasks, owner))
			return this::warnSelectionChanged;
		var cache = getCache();
		if (cache == null || !(cache.getModel().getDataFactory() instanceof DependencyNodeModelDataFactory factory))
			return null;
		List<SelectedLink> links = new ArrayList<>(rows.size());
		for (Node row : rows) {
			if (!(row.getImpl() instanceof Dependency edge))
				return this::warnSelectionChanged;
			if (!(edge.getPredecessor() instanceof NormalTask from) || !(edge.getSuccessor() instanceof NormalTask to)
					|| from.isReadOnly() || to.isReadOnly() || from.getProject() != project || to.getProject() != project
					|| from.getOwningProject() != project || to.getOwningProject() != project)
				return null; // The shared Delete action keeps the established cross-document route.
			if ((direction.isPredecessors() ? to : from) != owner
					|| !editableLocalTask(project, localTasks, from) || !editableLocalTask(project, localTasks, to))
				return this::warnSelectionChanged;
			links.add(new SelectedLink(row, edge, from, to, edge.getDependencyType(), edge.getLag(), edge.isDisabled()));
		}
		var plan = new LocalDeletion(owner, project, cache, cache.getModel(), factory,
			cache.getVisibleNodes().getProjectionIndex().topologyRevision(), List.copyOf(links));
		return () -> applyConfirmedLocalDeletion(plan);
	}

	private void applyConfirmedLocalDeletion(LocalDeletion plan) {
		boolean removed = ProjectMutationState.coordinated(() -> {
			if (!sameGrid(plan) || !sameSelection(plan))
				return false;
			Set<Task> localTasks = ordinaryLocalTasks(plan.project());
			if (localTasks == null)
				return false;
			Set<Dependency> unique = Collections.newSetFromMap(new IdentityHashMap<>());
			List<Dependency> exactEdges = new ArrayList<>(plan.links().size());
			for (SelectedLink link : plan.links()) {
				if (!editableLocalTask(plan.project(), localTasks, link.from())
						|| !editableLocalTask(plan.project(), localTasks, link.to()) || !link.isUnchanged())
					return false;
				if (unique.add(link.edge())) exactEdges.add(link.edge());
			}
			// The generic collection service skips absent edges. Validate the entire target set above
			// before calling it, against the same coordinated graph, so this gesture cannot accept only part.
			DependencyService.getInstance().remove(exactEdges, plan.factory(), true, plan.project());
			// This is a separate projection outline. Detach only its captured wrappers; do not ask
			// the dependency data factory to remove each edge again or rebuild all remaining rows.
			if (sameGrid(plan)) {
				Set<Node> uniqueRows = Collections.newSetFromMap(new IdentityHashMap<>());
				var removedRows = plan.links().stream().map(SelectedLink::row).filter(uniqueRows::add).toList();
				plan.outline().remove(removedRows, NodeModel.SILENT);
				plan.outline().getHierarchy().renumber();
				plan.outline().getHierarchy().fireRemoval(removedRows.toArray(Node[]::new));
			}
			return true;
		});
		if (!removed)
			warnSelectionChanged();
	}

	private void warnSelectionChanged() {
		Alert.warn(Messages.getString("Message.dependencySelectionChanged"), this);
	}

	private boolean sameGrid(LocalDeletion plan) {
		if (displayedTask != plan.owner() || (dialog != null && dialog.getObject() != plan.owner())
				|| getCache() != plan.cache() || plan.cache().getModel() != plan.outline()
				|| plan.outline().getDataFactory() != plan.factory())
			return false;
		var projection = plan.cache().getVisibleNodes().getProjectionIndex();
		if (projection.topologyRevision() != plan.topologyRevision())
			return false;
		Set<Node> visible = Collections.newSetFromMap(new IdentityHashMap<>());
		for (var projected : projection.nodes()) visible.add(projected.getNode());
		return plan.links().stream().allMatch(link -> visible.contains(link.row())
			&& attachedToOutline(plan.outline(), link.row()) && link.row().getImpl() == link.edge());
	}

	private boolean sameSelection(LocalDeletion plan) {
		List<Node> selected = getSelectedDeletableRows();
		if (selected.size() != plan.links().size())
			return false;
		for (int i = 0; i < selected.size(); i++)
			if (selected.get(i) != plan.links().get(i).row()) return false;
		return true;
	}

	private static Set<Task> ordinaryLocalTasks(Project project) {
		if (!project.isLocal() || project.isReadOnly() || project.isOpenedAsSubproject()
				|| project.getContainingSubprojectTask() != null || !project.getReferringSubprojectTasks().isEmpty()
				|| project.isResourcePoolProject() || project.isSharedResourcePoolUnresolved()
				|| project.getSharedResourcePoolProjectId() != 0L
				|| (project.getSharedResourcePoolFile() != null && !project.getSharedResourcePoolFile().isBlank()))
			return null;
		var pool = project.getResourcePool();
		if (pool == null) return null;
		var projects = pool.getProjects();
		if (projects.size() != 1 || projects.getFirst() != project)
			return null;
		Set<Task> tasks = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Task task : project.getTaskList()) {
			if (!(task instanceof NormalTask) || task.isSubproject() || task.isExternal() || task.isInSubproject()
					|| task.getProject() != project || task.getOwningProject() != project)
				return null;
			tasks.add(task);
		}
		return tasks;
	}

	private static boolean editableLocalTask(Project project, Set<Task> tasks, NormalTask task) {
		if (!tasks.contains(task) || task.isReadOnly())
			return false;
		var outline = project.getTaskModel();
		var node = outline.search(task);
		return node != null && node.getImpl() == task && attachedToOutline(outline, node);
	}

	private static boolean attachedToOutline(NodeModel outline, Node node) {
		Object root = outline.getRoot();
		for (TreeNode cursor = node.getParent(); cursor != null; cursor = cursor.getParent())
			if (cursor == root) return true;
		return false;
	}

	private record LocalDeletion(NormalTask owner, Project project, NodeModelCache cache, NodeModel outline,
			DependencyNodeModelDataFactory factory, long topologyRevision, List<SelectedLink> links) { }

	private record SelectedLink(Node row, Dependency edge, NormalTask from, NormalTask to, int type, long lag, boolean disabled) {
		private boolean isUnchanged() {
			return edge.getPredecessor() == from && edge.getSuccessor() == to && edge.getDependencyType() == type
				&& edge.getLag() == lag && edge.isDisabled() == disabled
				&& from.getSuccessorList().findRight(to) == edge && to.getPredecessorList().findLeft(from) == edge;
		}
	}

	@Override
	public void doDoubleClick(int row, int col) {
	}

	@Override
	public void doClick(int row, int col) {
		Object rowObject = getCurrentRowImpl();
		if (rowObject == null || ((SpreadSheetModel) getModel()).getFieldInColumn(col + 1) != clickField)
			return;
		Task endpoint = endpoint(rowObject);
		if (endpoint instanceof com.microproject.model.task.NormalTask normalTask) {
			dialog.setObject(normalTask);
			dialog.updateAll();
			normalTask.getDocument().getObjectSelectionEventManager().fire(this, normalTask);
		}
	}

	@Override
	public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
		Component component = super.prepareRenderer(renderer, row, column);
		Field field = ((SpreadSheetModel) getModel()).getFieldInColumn(column + 1);
		if (field == clickField) {
			JLabel label = (JLabel) component;
			label.setText("<html><a href=\"\">"
					+ TaskDependencyChoices.dependencyDisplayName((Task) dialog.getObject(), endpoint(
							((SpreadSheetModel) getModel()).getObjectInRow(row))) + "</a></html>");
		}
		return component;
	}

	private Task endpoint(Object rowObject) {
		if (!(rowObject instanceof Dependency dependency))
			return null;
		return (Task) (direction.predecessors ? dependency.getLeft() : dependency.getRight());
	}
}
