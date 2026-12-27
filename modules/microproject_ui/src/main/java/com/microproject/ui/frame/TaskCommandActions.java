/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.List;

import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.ResourceView;

/**
 * Registers the commands that change tasks: insert, link, outline, progress, schedule mode, leveling,
 * task moves and the timeline. Most run through {@link GraphicManager#dispatchTaskCommand}.
 */
final class TaskCommandActions {
	static final List<CommandId> MOVE_AND_TIMELINE = List.of(
		CommandId.TASK_MOVE_FORWARD_DAY, CommandId.TASK_MOVE_FORWARD_WEEK, CommandId.TASK_MOVE_FORWARD_FOUR_WEEKS,
		CommandId.TASK_MOVE_FORWARD_CUSTOM, CommandId.TASK_MOVE_BACK_DAY, CommandId.TASK_MOVE_BACK_WEEK,
		CommandId.TASK_MOVE_BACK_FOUR_WEEKS, CommandId.TASK_MOVE_BACK_CUSTOM, CommandId.TASK_ADD_TO_TIMELINE);

	private final GraphicManager manager;

	TaskCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_LEVEL_RESOURCES, new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;

			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (manager.isDocumentActive())
					manager.getCurrentFrame().doLevelResourcesDialog();
			}
		});
		registerTaskCommand(ACTION_INSERT_TASK, CommandId.INSERT, true);
		registerTaskCommand(ACTION_TASK_MODE_MANUAL, CommandId.TASK_MODE_MANUAL, false);
		registerTaskCommand(ACTION_TASK_MODE_AUTOMATIC, CommandId.TASK_MODE_AUTOMATIC, false);
		registerTaskCommand(ACTION_INACTIVATE_TASK, CommandId.INACTIVATE_TASK, false);
		registerTaskCommand(CommandId.RESPECT_LINKS.actionId(), CommandId.RESPECT_LINKS, false);
		manager.actionsMap.addHandler("TaskSplit", new SplitTaskRibbonAction());
		registerTaskCommand(ACTION_STATUS_DATE, CommandId.STATUS_DATE, false);
		registerTaskCommand(ACTION_MARK_ON_TRACK, CommandId.MARK_ON_TRACK, false);
		registerTaskCommand(ACTION_PERCENT_COMPLETE_0, CommandId.PERCENT_COMPLETE_0, false);
		registerTaskCommand(ACTION_PERCENT_COMPLETE_25, CommandId.PERCENT_COMPLETE_25, false);
		registerTaskCommand(ACTION_PERCENT_COMPLETE_50, CommandId.PERCENT_COMPLETE_50, false);
		registerTaskCommand(ACTION_PERCENT_COMPLETE_75, CommandId.PERCENT_COMPLETE_75, false);
		registerTaskCommand(ACTION_PERCENT_COMPLETE_100, CommandId.PERCENT_COMPLETE_100, false);
		registerTaskCommand(ACTION_INSERT_MILESTONE, CommandId.INSERT_MILESTONE, true);
		registerTaskCommand(ACTION_INSERT_SUMMARY, CommandId.INSERT_SUMMARY, true);
		manager.actionsMap.addHandler(ACTION_INSERT_RESOURCE, new InsertResourceAction());
		manager.actionsMap.addHandler(ACTION_INSERT_RECURRING, new RecurringTaskAction());
		manager.actionsMap.addHandler(ACTION_LINK, new LinkAction());
		manager.actionsMap.addHandler(ACTION_UNLINK, new UnlinkAction());
		manager.actionsMap.addHandler(ACTION_INDENT, new IndentAction());
		manager.actionsMap.addHandler(ACTION_OUTDENT, new OutdentAction());
		manager.actionsMap.addHandler(ACTION_MOVE_TASK_UP, new MoveTaskUpAction());
		manager.actionsMap.addHandler(ACTION_MOVE_TASK_DOWN, new MoveTaskDownAction());
		manager.actionsMap.addHandler(ACTION_COLLAPSE, new CollapseAction());
		manager.actionsMap.addHandler(ACTION_EXPAND, new ExpandAction());
		manager.actionsMap.addHandler(ACTION_HIDE_SELECTED_TASKS, new HideSelectedTasksAction());
		manager.actionsMap.addHandler(ACTION_SHOW_ALL_TASKS, new ShowAllTasksAction());
		for (var command : List.of(CommandId.RESOURCE_LEVEL_ALL, CommandId.RESOURCE_LEVEL_SELECTION,
				CommandId.RESOURCE_CLEAR_LEVEL_ALL, CommandId.RESOURCE_CLEAR_LEVEL_SELECTION,
				CommandId.NEXT_OVERALLOCATION))
			register(command, false);

		// The resource picker also refreshes the selected task's timeline state.
		register(CommandId.RESOURCE_LEVEL_RESOURCE, true);
		for (var command : MOVE_AND_TIMELINE)
			register(command, true);
	}

	private void register(CommandId command, boolean refreshTimeline) {
		manager.actionsMap.addHandler(command.actionId(), new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;

			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(command));
				if (!refreshTimeline) return;
				DocumentFrame frame = manager.getCurrentFrame();
				if (frame != null)
					manager.getMenuManager().setActionSelected(CommandId.TASK_ADD_TO_TIMELINE.actionId(),
						frame.isSelectedTaskOnTimeline());
			}
		});
	}

	/**
	 * A command that runs on the selected tasks and publishes its result; one that inserts needs a writable
	 * document. The frame decides what the command may do, so a frame that is visible but briefly not active
	 * is not refused here.
	 */
	private void registerTaskCommand(String actionId, CommandId command, boolean needsWritable) {
		manager.actionsMap.addHandler(actionId, new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;

			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(command));
			}

			@Override protected boolean allowed(boolean enable) {
				return !needsWritable || !enable || manager.isDocumentWritable();
			}
		});
	}

	private final class RecurringTaskAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doRecurringTaskDialog();
		}
	}

	/** Starts the existing interactive Gantt split mode from the Task ribbon. */
	private final class SplitTaskRibbonAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			GanttView ganttView = manager.getActiveGanttView();
			if (ganttView != null && ganttView.getGantt() != null
					&& ganttView.getGantt().getInteractor().setSplitMode())
				com.microproject.ui.ribbon.DocumentFocusReturn.commandOwnsFocus(ganttView.getGantt());
		}
		@Override protected boolean allowed(boolean enable) {
			return !enable || (manager.isActiveGanttView() && manager.canStartSplitOnActiveGantt());
		}
	}

	final class LinkAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.LINK.actionId(), "no-active-document"));
			if (manager.isDocumentActive()) {
				if (!manager.getCurrentFrame().hasTaskSelection(true, 2, true)) {
					manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.LINK.actionId(), "selection-too-small")
						.withSelectedTaskIds(manager.selectedTaskIdsForActiveFrame()));
					return;
				}
				if (manager.beforeActionRoute("link"))
					return;
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.LINK));
			}
		}
	}

	final class UnlinkAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.UNLINK.actionId(), "no-active-document"));
			if (manager.isDocumentActive()) {
				if (!manager.getCurrentFrame().hasTaskSelection(true, 1, true)) {
					manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.UNLINK.actionId(), "no-selection")
						.withSelectedTaskIds(manager.selectedTaskIdsForActiveFrame()));
					return;
				}
				if (manager.beforeActionRoute("unlink"))
					return;
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.UNLINK));
			}
		}
	}

	final class ExpandAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.getCurrentFrame().hasTaskSelection(false, 1, false))
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.EXPAND));
			else
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.EXPAND.actionId(), "no-selection")
					.withSelectedTaskIds(manager.selectedTaskIdsForActiveFrame()));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	final class CollapseAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.getCurrentFrame().hasTaskSelection(false, 1, false))
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.COLLAPSE));
			else
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.COLLAPSE.actionId(), "no-selection")
					.withSelectedTaskIds(manager.selectedTaskIdsForActiveFrame()));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class HideSelectedTasksAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive()) {
				manager.publishTaskCommandOutcome(this,
					RibbonCommandResult.rejected(CommandId.HIDE_SELECTED.actionId(), "no-active-document"));
				return;
			}
			manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.HIDE_SELECTED));
		}
		protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentWritable();
		}
	}

	private final class ShowAllTasksAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive()) {
				manager.publishTaskCommandOutcome(this,
					RibbonCommandResult.rejected(CommandId.SHOW_ALL.actionId(), "no-active-document"));
				return;
			}
			manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.SHOW_ALL));
		}
		protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentWritable();
		}
	}

	private final class IndentAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.INDENT.actionId(), "no-active-document"));
			if (manager.isDocumentActive() && manager.getCurrentFrame().hasTaskSelection(true, 1, false))
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.INDENT));
			else if (manager.isDocumentActive())
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.INDENT.actionId(), "no-selection")
					.withSelectedTaskIds(manager.selectedTaskIdsForActiveFrame()));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class OutdentAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.OUTDENT.actionId(), "no-active-document"));
			if (manager.isDocumentActive() && manager.getCurrentFrame().hasTaskSelection(true, 1, false))
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.OUTDENT));
			else if (manager.isDocumentActive())
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.OUTDENT.actionId(), "no-selection")
					.withSelectedTaskIds(manager.selectedTaskIdsForActiveFrame()));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class MoveTaskUpAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.getCurrentFrame().hasTaskSelection(false,1,false)) manager.getCurrentFrame().doMoveSelectedTasks(-1);
		}
		protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentWritable();
		}
	}

	private final class MoveTaskDownAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.getCurrentFrame().hasTaskSelection(false,1,false)) manager.getCurrentFrame().doMoveSelectedTasks(1);
		}
		protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentWritable();
		}
	}

	/** Routes the Resource ribbon command to the resource sheet's canonical New action. */
	private final class InsertResourceAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;

		@Override
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame == null || !(frame.getActiveTopView() instanceof ResourceView)
					|| frame.getProject() == null || frame.getProject().isReadOnly())
				return;
			ResourceView resourceView = (ResourceView) frame.getActiveTopView();
			int[] selectedRows = resourceView.getSpreadSheet().getSelectedRows();
			manager.finishAnyOperations();
			resourceView.getSpreadSheet().executeAction(MenuActionConstants.ACTION_INSERT_RESOURCE, selectedRows);
		}

		@Override
		protected boolean allowed(boolean enable) {
			return !enable || manager.resourceType && manager.isDocumentWritable();
		}
	}
}
