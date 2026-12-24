/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.menu;

import java.awt.event.ActionEvent;
import java.beans.PropertyChangeListener;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JComponent;

import com.microproject.ribbon.RibbonCommandInvocation;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ribbon.RibbonCommandSource;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.diagnostics.UiButtonDiagnostics;

/**
 * Connects the menu action registry to the standalone ribbon surface.
 *
 * <p>Every physical ribbon button, including a responsive overflow button,
 * invokes {@link #dispatch(RibbonCommandInvocation)}.  The menu action is kept
 * as the one command implementation; it is not also installed as a competing
 * button listener.</p>
 */
public final class MenuRibbonCommandSource implements RibbonCommandSource {
	private static final Logger logger = Logger.getLogger(MenuRibbonCommandSource.class.getName());
	/**
	 * Ribbon commands with an action of their own that do the work of a command the keyboard reaches
	 * under another name. The screen tip shows the key of that command.
	 */
	private static final Map<String, String> SHORTCUT_OWNERS = Map.of(
		"RibbonTaskInformation", MenuActionConstants.ACTION_INFORMATION,
		"RibbonResourceInformation", MenuActionConstants.ACTION_INFORMATION,
		"RibbonAssignmentInformation", MenuActionConstants.ACTION_INFORMATION,
		"RibbonFont", MenuActionConstants.ACTION_TEXT_STYLES,
		"RibbonZoomIn", MenuActionConstants.GANTT_KEYPAD_ZOOM_IN,
		"RibbonZoomOut", MenuActionConstants.GANTT_KEYPAD_ZOOM_OUT);

	private final ExtToolBarFactory factory;
	private final Map<String, CommandBinding> bindingsById = new LinkedHashMap<>();
	private javax.swing.InputMap documentShortcuts;

	public MenuRibbonCommandSource(ExtToolBarFactory factory) {
		this.factory = java.util.Objects.requireNonNull(factory);
	}

	@Override
	public AbstractButton createButton(String commandId) {
		try {
			return bind(factory.createJButton(commandId), commandId);
		} catch (Exception exception) {
			throw new IllegalStateException("Unable to create ribbon command " + commandId, exception);
		}
	}

	@Override
	public Action createAction(String commandId) {
		CommandBinding binding = bindingsById.computeIfAbsent(commandId, CommandBinding::new);
		if (binding.command == null) {
			Action action = factory.getActionForId(commandId);
			if (action == null) throw new IllegalStateException("Ribbon command has no Action: " + commandId);
			bindCommand(action, commandId);
		}
		return binding.dispatchAction;
	}

	@Override
	public void registerCommandControl(String commandId, JComponent control) {
		factory.registerRibbonControl(commandId, Objects.requireNonNull(control));
	}

	@Override
	public List<JComponent> getCommandControls(String actionId) {
		return factory.getRibbonControlsFromId(actionId);
	}

	@Override
	public void unregisterCommandControls(Collection<? extends JComponent> controls) {
		factory.unregisterRibbonControls(controls);
	}

	@Override
	public AbstractButton createTransientButton(String commandId) {
		try {
			AbstractButton button = bind(factory.createUnregisteredJButton(commandId), commandId);
			bindingsById.get(commandId).addTransientButton(button);
			return button;
		} catch (Exception exception) {
			throw new IllegalStateException("Unable to create transient ribbon command " + commandId, exception);
		}
	}

	/** Supplies the root-pane map that owns the document-wide shortcuts. */
	public void setDocumentShortcuts(javax.swing.InputMap inputMap) {
		documentShortcuts = inputMap;
	}

	@Override
	public javax.swing.KeyStroke getShortcut(String commandId) {
		return ShortcutHints.primary(documentShortcuts,
			actionKey(SHORTCUT_OWNERS.getOrDefault(commandId, commandId)), this::actionKey);
	}

	private String actionKey(String id) {
		String actionId = factory.getActionStringFromId(id);
		return actionId == null ? id : actionId;
	}

	@Override
	public String getActionId(String commandId) {
		return factory.getActionStringFromId(commandId);
	}

	@Override
	public List<AbstractButton> getButtons(String actionId) {
		List<AbstractButton> buttons = factory.getButtonsFromId(actionId);
		return buttons == null ? List.of() : List.copyOf(buttons);
	}

	@Override
	public void unregisterButtons(Collection<? extends AbstractButton> buttons) {
		factory.unregisterButtons(buttons);
	}

	@Override
	public RibbonCommandResult dispatch(RibbonCommandInvocation invocation) {
		Objects.requireNonNull(invocation, "invocation");
		return SwingUiDispatcher.callAndWait(() -> dispatchOnEdt(invocation));
	}

	private AbstractButton bind(AbstractButton button, String commandId) {
		button.setAction(bindCommand(button.getAction(), commandId));
		button.setActionCommand(commandId);
		return button;
	}

	private Action bindCommand(Action buttonAction, String commandId) {
		CommandBinding binding = bindingsById.computeIfAbsent(commandId, ignored -> new CommandBinding(commandId));
		Action command = UiButtonDiagnostics.unwrapAction(buttonAction);
		// A transient popup may be created from a registered button that already
		// carries this source's dispatcher.  Never install that dispatcher as its
		// own legacy command: doing so makes the popup click recurse and appear to
		// do nothing.
		if (binding.isDispatchAction(buttonAction, command))
			command = binding.command;
		if (command == null) throw new IllegalStateException("Ribbon command has no Action: " + commandId);
		binding.setCommand(command);
		return binding.dispatchAction;
	}

	private RibbonCommandResult dispatchOnEdt(RibbonCommandInvocation invocation) {
		CommandBinding binding = bindingsById.get(invocation.commandId());
		if (binding == null)
			return rejected(invocation.commandId(), "unknown-command");
		Action action = binding.command;
		if (action == null || !action.isEnabled()) {
			RibbonCommandResult result = rejected(invocation.commandId(), "disabled");
			binding.publishResult(result);
			return result;
		}
		// Semantic properties belong to this invocation.  Leaving the previous
		// value on the legacy action made a later NO_CHANGE/DISPATCHED click look
		// like the preceding CHANGED click.
		action.putValue(RibbonCommandResult.STATUS_ACTION_PROPERTY, null);
		action.putValue(RibbonCommandResult.REASON_ACTION_PROPERTY, null);
		action.putValue(RibbonCommandResult.SELECTED_TASK_IDS_ACTION_PROPERTY, null);
		action.putValue(RibbonCommandResult.AFFECTED_TASK_IDS_ACTION_PROPERTY, null);
		action.putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY, null);
		action.putValue(RibbonCommandResult.ACTIVE_VIEW_ACTION_PROPERTY, null);
		try {
			action.actionPerformed(new ActionEvent(invocation.source() == null ? action : invocation.source(),
				ActionEvent.ACTION_PERFORMED,
				invocation.value() == null ? invocation.commandId() : invocation.value()));
			RibbonCommandResult result = resultFromAction(invocation.commandId(), action);
			binding.publishResult(result);
			return result;
		} catch (RuntimeException | Error failure) {
			RibbonCommandResult result = RibbonCommandResult.failed(invocation.commandId(), failure);
			binding.publishResult(result);
			logger.log(Level.WARNING, "UI_COMMAND_FAILURE id=" + invocation.commandId()
				+ " reason=" + result.reason(), failure);
			return result;
		}
	}

	private RibbonCommandResult resultFromAction(String commandId, Action action) {
		Object completeResult = action.getValue(RibbonCommandResult.RESULT_ACTION_PROPERTY);
		if (completeResult instanceof RibbonCommandResult result)
			return result;
		Object semantic = action.getValue(RibbonCommandResult.STATUS_ACTION_PROPERTY);
		Object reason = action.getValue(RibbonCommandResult.REASON_ACTION_PROPERTY);
		Object selectedIds = action.getValue(RibbonCommandResult.SELECTED_TASK_IDS_ACTION_PROPERTY);
		Object ids = action.getValue(RibbonCommandResult.AFFECTED_TASK_IDS_ACTION_PROPERTY);
		List<Long> selected = selectedIds instanceof List<?> list ? list.stream().filter(Number.class::isInstance)
			.map(value -> ((Number) value).longValue()).toList() : List.of();
		List<Long> affected = ids instanceof List<?> list ? list.stream().filter(Number.class::isInstance)
			.map(value -> ((Number) value).longValue()).toList() : List.of();
		String rejectionReason = reason == null ? "" : reason.toString();
		String activeView = Objects.toString(action.getValue(RibbonCommandResult.ACTIVE_VIEW_ACTION_PROPERTY), "");
		if (semantic instanceof RibbonCommandResult.Status status)
			return new RibbonCommandResult(commandId, status, rejectionReason, selected, affected, activeView);
		return RibbonCommandResult.dispatched(commandId);
	}

	private RibbonCommandResult rejected(String commandId, String reason) {
		RibbonCommandResult result = RibbonCommandResult.rejected(commandId, reason);
		logger.fine("UI_COMMAND_FAILURE id=" + commandId + " reason=" + reason);
		return result;
	}

	private final class CommandBinding {
		private final String commandId;
		private final Action dispatchAction;
		private Action command;
		private PropertyChangeListener enabledListener;
		private final Set<AbstractButton> transientButtons = Collections.newSetFromMap(new WeakHashMap<>());

		private CommandBinding(String commandId) {
			this.commandId = commandId;
			this.dispatchAction = UiButtonDiagnostics.wrapAction(commandId, new RibbonDispatchAction());
		}

		private boolean isDispatchAction(Action candidate, Action unwrappedCandidate) {
			return candidate == dispatchAction
				|| unwrappedCandidate == UiButtonDiagnostics.unwrapAction(dispatchAction);
		}

		private void setCommand(Action next) {
			if (command == next) return;
			if (command != null && enabledListener != null)
				command.removePropertyChangeListener(enabledListener);
			command = next;
				enabledListener = event -> {
				if ("enabled".equals(event.getPropertyName())) dispatchAction.setEnabled(command.isEnabled());
				if (Action.NAME.equals(event.getPropertyName())) dispatchAction.putValue(Action.NAME, event.getNewValue());
				if (Action.SELECTED_KEY.equals(event.getPropertyName())) updateSelectedState(event.getNewValue());
				if (Action.SHORT_DESCRIPTION.equals(event.getPropertyName())) forwardDescription(event.getNewValue());
			};
			command.addPropertyChangeListener(enabledListener);
			dispatchAction.setEnabled(command.isEnabled());
			dispatchAction.putValue(Action.NAME, command.getValue(Action.NAME));
			updateSelectedState(command.getValue(Action.SELECTED_KEY));
			forwardDescription(command.getValue(Action.SHORT_DESCRIPTION));
		}

		// Swing copies SHORT_DESCRIPTION onto every button bound to the dispatcher.  The
		// ribbon builds its own screen tips, and a context-menu Action bound to the same
		// command carries none, so forwarding its null would erase those screen tips.
		private void forwardDescription(Object description) {
			if (description != null) dispatchAction.putValue(Action.SHORT_DESCRIPTION, description);
		}

		private void addTransientButton(AbstractButton button) {
			transientButtons.add(button);
			button.setSelected(Boolean.TRUE.equals(dispatchAction.getValue(Action.SELECTED_KEY)));
		}

		private void updateSelectedState(Object selected) {
			dispatchAction.putValue(Action.SELECTED_KEY, selected);
			boolean isSelected = Boolean.TRUE.equals(selected);
			for (AbstractButton button : transientButtons) button.setSelected(isSelected);
		}

		private void publishResult(RibbonCommandResult result) {
			updateSelectedState(command == null ? null : command.getValue(Action.SELECTED_KEY));
			dispatchAction.putValue(RibbonCommandResult.STATUS_ACTION_PROPERTY, result.status());
			dispatchAction.putValue(RibbonCommandResult.REASON_ACTION_PROPERTY, result.reason());
			dispatchAction.putValue(RibbonCommandResult.SELECTED_TASK_IDS_ACTION_PROPERTY, result.selectedTaskIds());
			dispatchAction.putValue(RibbonCommandResult.AFFECTED_TASK_IDS_ACTION_PROPERTY, result.affectedTaskIds());
			dispatchAction.putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY, result);
			dispatchAction.putValue(RibbonCommandResult.ACTIVE_VIEW_ACTION_PROPERTY, result.activeViewId());
		}

		private final class RibbonDispatchAction extends AbstractAction {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				dispatch(new RibbonCommandInvocation(commandId,
					RibbonCommandInvocation.Origin.RIBBON_BUTTON, event == null ? null : event.getSource()));
			}
		}
	}
}
