/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.node.transform.CommonTransformFactory;
import com.microproject.node.transform.ViewConfiguration;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.dialog.ResourceSortOrderPanel;
import com.microproject.ui.dialog.TaskSortOptionsPanel;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.toolbar.TransformComboBox;
import com.microproject.ui.toolbar.TransformComboBoxModel;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.views.ResourceView;

/**
 * Registers the commands that filter, group, sort and highlight the active view, and re-reads the ribbon
 * lists that show it.
 */
final class ViewTransformCommands {
	private static final Logger logger = Logger.getLogger(ViewTransformCommands.class.getName());
	static final String RIBBON_FILTER_ID = "RibbonChooseFilter";
	static final String RIBBON_GROUP_ID = "RibbonChooseGroup";
	static final String RIBBON_HIGHLIGHT_ID = "RibbonHighlight";

	private final GraphicManager manager;

	ViewTransformCommands(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_CLEAR_FILTER, new ClearFilterAction());
		manager.actionsMap.addHandler("QuickSortStartDate", new QuickSortAction("QuickSortStartDate", "Sorter.StartDate", "Field.start"));
		manager.actionsMap.addHandler("QuickSortFinishDate", new QuickSortAction("QuickSortFinishDate", "Sorter.FinishDate", "Field.finish"));
		manager.actionsMap.addHandler("QuickSortPriority", new QuickSortAction("QuickSortPriority", "Field.priority", "Field.priority"));
		manager.actionsMap.addHandler("QuickSortCost", new QuickSortAction("QuickSortCost", "Sorter.Cost", "Field.cost"));
		manager.actionsMap.addHandler("QuickSortId", new QuickSortAction("QuickSortId", null, "Field.id"));
		// Legacy menu ids remain aliases of the canonical transform commands.  A
		// single action instance keeps menu, ribbon and toolbar behavior identical.
		TransformAction filterTransform = new TransformAction(TransformComboBoxModel.FILTER);
		TransformAction sortTransform = new SortOrderAction();
		TransformAction groupTransform = new TransformAction(TransformComboBoxModel.GROUPER);
		manager.actionsMap.addHandler(ACTION_FILTER, filterTransform);
		manager.actionsMap.addHandler(ACTION_CHOOSE_FILTER, filterTransform);
		// Highlight is chosen from the ribbon drop-down list (see RibbonDropDownLists); the command itself has nothing to run.
		manager.actionsMap.addHandler(ACTION_HIGHLIGHT_FILTER, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) { }
		});
		manager.actionsMap.addHandler(ACTION_HIGHLIGHT_CLEAR, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) { clearHighlight(); }
		});
		manager.actionsMap.addHandler(ACTION_SORT, sortTransform);
		manager.actionsMap.addHandler(ACTION_CHOOSE_SORT, sortTransform);
		manager.actionsMap.addHandler(ACTION_GROUP, groupTransform);
		manager.actionsMap.addHandler(ACTION_CHOOSE_GROUP, groupTransform);
	}

	static ViewConfiguration configurationOf(DocumentFrame frame, int type) {
		if (frame == null) return null;
		if (type == TransformComboBoxModel.FILTER && frame.getNamedFilterChart() != null)
			return frame.getNamedFilterChart().getFilterConfiguration();
		return frame.topTransformConfiguration();
	}

	void showChooser(int type, Action action, String actionId, List<Node> taskSortSelection) {
		if (!manager.isDocumentActive())
			return;
		TransformComboBox combo = new TransformComboBox(manager.getMenuManager(), actionId, type);
		combo.setView(configurationOf(manager.getCurrentFrame(), type));
		if (combo.getItemCount() == 0)
			return;
		if (combo.getSelectedIndex() < 0)
			combo.setSelectedIndex(0);
		boolean taskSort = type == TransformComboBoxModel.SORTER
				&& manager.getCurrentFrame() != null
				&& !(manager.getCurrentFrame().getActiveTopView() instanceof ResourceView)
				&& manager.getCurrentFrame().getProject() != null
				&& !manager.getCurrentFrame().getProject().isReadOnly();
		boolean taskViewSort = type == TransformComboBoxModel.SORTER
				&& manager.getCurrentFrame() != null
				&& !(manager.getCurrentFrame().getActiveTopView() instanceof ResourceView)
				&& manager.getCurrentFrame().getProject() != null;
		JComboBox<String> sortDirection = taskViewSort
				? new JComboBox<>(new String[] {
					Messages.getString("ResourceSortOrder.Ascending"),
					Messages.getString("ResourceSortOrder.Descending") }) : null;
		if (sortDirection != null) {
			sortDirection.setName("microproject.taskSort.direction");
			ViewTransformer viewTransform = ((TransformComboBoxModel) combo.getModel()).getView().getTransform();
			boolean[] lastNonNoneAscending = { viewTransform.isUserSorterAscending() };
			sortDirection.setSelectedIndex(lastNonNoneAscending[0] ? 0 : 1);
			sortDirection.addActionListener(event -> {
				boolean noneSelected = combo.getSelectedItem() instanceof CommonTransformFactory factory
						&& ViewTransformer.SORTER_NONE_ID.equals(factory.getId());
				if (!noneSelected) lastNonNoneAscending[0] = sortDirection.getSelectedIndex() == 0;
			});
			Runnable syncSortDirection = () -> {
				boolean noneSelected = combo.getSelectedItem() instanceof CommonTransformFactory factory
						&& ViewTransformer.SORTER_NONE_ID.equals(factory.getId());
				if (noneSelected) sortDirection.setSelectedIndex(0);
				else sortDirection.setSelectedIndex(lastNonNoneAscending[0] ? 0 : 1);
				sortDirection.setEnabled(!noneSelected);
			};
			combo.addActionListener(event -> syncSortDirection.run());
			syncSortDirection.run();
		}
		JCheckBox permanentOrder = taskSort
				? new JCheckBox(manager.getMenuManager().getString("Sort.PermanentTaskOrder")) : null;
		TaskSortOptionsPanel taskSortOptions = null;
		if (taskViewSort) {
			ViewTransformer taskViewTransformer = ((TransformComboBoxModel) combo.getModel()).getView().getTransform();
			TaskSortSpec current = taskViewTransformer.getTaskSortSpec();
			List<CommonTransformFactory> sortChoices = new ArrayList<>();
			for (int index = 0; index < combo.getItemCount(); index++)
				if (combo.getItemAt(index) instanceof CommonTransformFactory factory) sortChoices.add(factory);
			taskSortOptions = new TaskSortOptionsPanel(sortChoices, current);
			if (permanentOrder != null) {
				permanentOrder.setName("microproject.taskSort.permanentOrder");
				permanentOrder.setEnabled(current.keepOutline());
				taskSortOptions.addKeepOutlineListener(event -> {
					boolean keepOutline = event.getStateChange() == java.awt.event.ItemEvent.SELECTED;
					if (!keepOutline) permanentOrder.setSelected(false);
					permanentOrder.setEnabled(keepOutline);
				});
			}
		}
		JPanel chooser = new JPanel(new BorderLayout(0, 8));
		chooser.add(combo, BorderLayout.CENTER);
		if (taskSortOptions != null) chooser.add(taskSortOptions, BorderLayout.NORTH);
		if (sortDirection != null || permanentOrder != null) {
			JPanel options = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
			if (sortDirection != null) {
				options.add(new JLabel(Messages.getString("ResourceSortOrder.Order")));
				options.add(sortDirection);
			}
			if (permanentOrder != null) options.add(permanentOrder);
			chooser.add(options, BorderLayout.SOUTH);
		}
		int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(), chooser,
				manager.getMenuManager().getString(actionId + ".text"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
		if (choice == JOptionPane.OK_OPTION) {
			if (permanentOrder != null && permanentOrder.isSelected()) {
				int confirm = PopupDialogSupport.showConfirmDialog(manager.getFrame(),
						manager.getMenuManager().getString("Sort.PermanentTaskOrderConfirm"),
						manager.getMenuManager().getString("Sort.PermanentTaskOrder"),
						JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, JOptionPane.NO_OPTION);
				if (confirm != JOptionPane.YES_OPTION) {
					manager.publishTaskCommandOutcome(action, new RibbonCommandResult(actionId, RibbonCommandResult.Status.NO_CHANGE,
							"permanent-sort-cancelled").withActiveView(manager.getCurrentFrame().getTopViewId()));
					return;
				}
				CommonTransformFactory factory = (CommonTransformFactory) combo.getSelectedItem();
				TaskSortSpec sortSpec = taskSortSpec(combo, sortDirection, taskSortOptions);
				try {
					if (!sortSpec.keepOutline()) {
						manager.publishTaskCommandOutcome(action, RibbonCommandResult.rejected(actionId, "permanent-sort-requires-outline"));
						return;
					}
					if (factory == null || sortSpec.keys().isEmpty()) {
						manager.publishTaskCommandOutcome(action, RibbonCommandResult.rejected(actionId, "invalid-sorter"));
						return;
					}
					DocumentFrame frame = manager.getCurrentFrame();
					Project sortingProject = frame.getProject();
					NodeModel taskModel = frame.getTaskModel();
					if (!(taskModel instanceof DefaultNodeModel defaultNodeModel)) {
						manager.publishTaskCommandOutcome(action, RibbonCommandResult.rejected(actionId, "unsupported-task-model"));
						return;
					}
					boolean changed = defaultNodeModel.sortOutlineBy(sortSpec.comparator(), NodeModel.NORMAL);
					if (changed) {
						for (int index = 0; index < combo.getItemCount(); index++) {
							Object item = combo.getItemAt(index);
							if (item instanceof CommonTransformFactory noneFactory
									&& ViewTransformer.SORTER_NONE_ID.equals(noneFactory.getId())) {
								combo.setSelectedItem(noneFactory);
								((TransformComboBoxModel) combo.getModel()).getView().getTransform()
									.setTaskSortSpec(TaskSortSpec.outlineDefault());
								break;
							}
						}
						if (frame.getActiveSpreadSheet() instanceof SpreadSheet taskSheet && !taskSortSelection.isEmpty()) {
							List<Node> selectionToRestore = List.copyOf(taskSortSelection);
							SwingUtilities.invokeLater(() -> {
								if (manager.getCurrentFrame() == frame && frame.getProject() == sortingProject
										&& frame.getActiveSpreadSheet() == taskSheet)
									taskSheet.restoreTaskRowSelection(selectionToRestore);
							});
						}
					}
					manager.publishTaskCommandOutcome(action, (changed ? RibbonCommandResult.changed(actionId)
							: RibbonCommandResult.noChange(actionId)).withActiveView(frame.getTopViewId()));
				} catch (Exception exception) {
					logger.log(Level.WARNING, "Unable to apply permanent task order", exception);
					manager.publishTaskCommandOutcome(action, RibbonCommandResult.rejected(actionId, "sort-failed"));
				}
				return;
			}
			if (taskSortOptions != null) {
				ViewTransformer taskViewTransformer = ((TransformComboBoxModel) combo.getModel()).getView().getTransform();
				taskViewTransformer.setTaskSortSpec(taskSortSpec(combo, sortDirection, taskSortOptions));
			} else if (sortDirection == null) combo.transformBasedOnValue();
			else combo.transformBasedOnValue(sortDirection.getSelectedIndex() == 0);
		}
	}

	private TaskSortSpec taskSortSpec(TransformComboBox combo, JComboBox<String> direction, TaskSortOptionsPanel options) {
		List<TaskSortSpec.Key> keys = new ArrayList<>();
		Object selected = combo.getSelectedItem();
		if (selected instanceof CommonTransformFactory factory && factory.getId() != null
				&& !ViewTransformer.SORTER_NONE_ID.equals(factory.getId())) {
			keys.add(new TaskSortSpec.Key(factory.getId(), direction == null || direction.getSelectedIndex() == 0));
			for (TaskSortSpec.Key key : options.getAdditionalKeys()) {
				if (keys.stream().noneMatch(existing -> existing.fieldId().equals(key.fieldId()))) keys.add(key);
			}
		}
		return new TaskSortSpec(keys, options.isKeepOutline());
	}

	/** Switches the View &gt; Data Highlight of the active view off; the rows and the filter are untouched. */
	void clearHighlight() {
		DocumentFrame frame = manager.getCurrentFrame();
		ViewConfiguration view = frame == null || frame.getTopViewId() == null
			? null : frame.topTransformConfiguration();
		if (view == null || view.getTransform() == null)
			return;
		manager.setMeAsLastGraphicManager();
		view.getTransform().setHighlightFilterId(ViewTransformer.FILTER_NONE_ID);
		refreshList(RIBBON_HIGHLIGHT_ID);
	}

	/** The value belongs to the view of the active document, so the ribbon of another window keeps its own. */
	void refreshList(String id) {
		DocumentFrame frame = manager.getCurrentFrame();
		manager.getMenuManager().refreshRibbonDropDown(id, frame == null ? null : SwingUtilities.getWindowAncestor(frame));
	}

	void refreshLists() {
		manager.refreshNamedFilterRibbon();
		refreshList(RIBBON_GROUP_ID);
		refreshList(RIBBON_HIGHLIGHT_ID);
	}

	/**
	 * Sort quick sort (ascending) by one field of the active view. Task views use the
	 * view's sorter {@code taskSorterId} (outline order when {@code null}); resource views sort
	 * by {@code resourceFieldId} and reject the command when that column is not shown.
	 */
	private final class QuickSortAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private final String commandId;
		private final String taskSorterId;
		private final String resourceFieldId;
		QuickSortAction(String commandId, String taskSorterId, String resourceFieldId) {
			this.commandId = commandId;
			this.taskSorterId = taskSorterId;
			this.resourceFieldId = resourceFieldId;
		}
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.getCurrentFrame();
			if (!manager.isDocumentActive() || frame == null) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(commandId, "no-active-document"));
				return;
			}
			if (frame.getActiveTopView() instanceof ResourceView resourceView) {
				List<ResourceView.SortKey> previousKeys = resourceView.getSortKeys();
				if (!resourceView.applySortOrder(resourceFieldId, true)) {
					manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(commandId, "invalid-sort-field")
						.withActiveView(frame.getTopViewId()));
					return;
				}
				manager.publishTaskCommandOutcome(this, (previousKeys.equals(resourceView.getSortKeys())
					? RibbonCommandResult.noChange(commandId) : RibbonCommandResult.changed(commandId))
					.withActiveView(frame.getTopViewId()));
				return;
			}
			ViewConfiguration view =
				frame.topTransformConfiguration();
			if (view == null || view.getTransform() == null) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(commandId, "no-sortable-view"));
				return;
			}
			TaskSortSpec spec = taskSorterId == null ? TaskSortSpec.outlineDefault()
				: new TaskSortSpec(List.of(new TaskSortSpec.Key(taskSorterId, true)), true);
			boolean same = spec.equals(view.getTransform().getTaskSortSpec());
			view.getTransform().setTaskSortSpec(spec);
			manager.publishTaskCommandOutcome(this, (same ? RibbonCommandResult.noChange(commandId)
				: RibbonCommandResult.changed(commandId)).withActiveView(frame.getTopViewId()));
		}
	}

	private class TransformAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private final int type;
		public TransformAction(int type) {
			this.type = type;
		}
		public void actionPerformed(ActionEvent e) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive())
				return;
			String actionId = switch (type) {
			case TransformComboBoxModel.SORTER -> ACTION_CHOOSE_SORT;
			case TransformComboBoxModel.GROUPER -> ACTION_CHOOSE_GROUP;
			default -> ACTION_CHOOSE_FILTER;
			};
			if (!manager.beforeChooserRoute(actionId))
				return;
			CommonSpreadSheet spreadSheet = manager.getCurrentFrame().getTopSpreadSheet();
			List<Node> taskSortSelection = List.of();
			if (type == TransformComboBoxModel.SORTER && spreadSheet != null)
				taskSortSelection = new ArrayList<>(spreadSheet.getSelectedNodes());
			if (spreadSheet != null) {
				if (spreadSheet.isEditing())
					spreadSheet.getCellEditor().stopCellEditing();
				if (type != TransformComboBoxModel.SORTER) spreadSheet.clearSelection();
			}
			if (e.getSource() instanceof TransformComboBox combo) {
				combo.transformBasedOnValue();
				return;
			}
			showChooser(type, this, actionId, taskSortSelection);
			refreshLists();
		}
	}

	/** Opens Resource Sort Order through the existing resource-view sort pipeline. */
	private final class SortOrderAction extends TransformAction {
		private static final long serialVersionUID = 1L;
		public SortOrderAction() { super(TransformComboBoxModel.SORTER); }

		@Override
		public void actionPerformed(ActionEvent event) {
			String commandId = event == null || event.getActionCommand() == null
					? ACTION_SORT : event.getActionCommand();
			if (event.getSource() instanceof TransformComboBox) {
				super.actionPerformed(event);
				return;
			}
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive()) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(commandId, "no-active-document"));
				return;
			}
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame == null || !(frame.getActiveTopView() instanceof ResourceView resourceView)) {
				super.actionPerformed(event);
				return;
			}
			if (!manager.beforeChooserRoute("SortOrder")) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(commandId, "route-rejected"));
				return;
			}
			ResourceSortOrderPanel panel = new ResourceSortOrderPanel(resourceView.getResourceSortFields(),
				resourceView.getSortKeys());
			int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(), panel,
				Messages.getString("ResourceSortOrder.Title"), JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
			if (choice != JOptionPane.OK_OPTION) {
				manager.publishTaskCommandOutcome(this, new RibbonCommandResult(commandId, RibbonCommandResult.Status.NO_CHANGE,
					"dialog-cancelled").withActiveView(frame.getTopViewId()));
				return;
			}
			List<ResourceView.SortKey> previousKeys = resourceView.getSortKeys();
			boolean applied = resourceView.applySortOrder(panel.getKeys());
			if (!applied) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(commandId, "invalid-sort-field"));
				return;
			}
			boolean changed = !previousKeys.equals(resourceView.getSortKeys());
			manager.publishTaskCommandOutcome(this, (changed ? RibbonCommandResult.changed(commandId) : RibbonCommandResult.noChange(commandId))
				.withActiveView(frame.getTopViewId()));
		}
	}

	/** Clears the active view's user filter without changing project data. */
	private final class ClearFilterAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive()) return;
			DocumentFrame frame = manager.getCurrentFrame();
			ViewConfiguration view =
				configurationOf(frame, TransformComboBoxModel.FILTER);
			if (view == null || view.getTransform() == null) return;
			boolean chart = frame.getNamedFilterChart() != null;
			if (!view.getTransform().isNoneFilter()) {
				view.getTransform().setUserFilterId(
					ViewTransformer.FILTER_NONE_ID);
				if (!chart)
					frame.bindTransformControls();
			}
			if (chart)
				manager.refreshNamedFilterRibbon();
			else
				manager.setButtonState(frame.getSelectedImpl(), frame.getProject());
		}
		@Override protected boolean allowed(boolean enable) {
			// This action is reachable only by the document-wide F3 binding.  Keep it
			// enabled for every active document: when no filter is active it is a
			// deterministic no-op, and a later filter activation cannot leave a stale
			// disabled Action in the root-pane map.
			return !enable || manager.isDocumentActive();
		}
	}
}
