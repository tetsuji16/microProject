/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_LEVEL_RESOURCES;

import java.awt.event.ActionEvent;
import java.util.List;

import com.microproject.ribbon.CommandId;
import com.microproject.ui.menu.MenuActionsMap;

/** Registers the window's leveling, task move and timeline actions. */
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
}
