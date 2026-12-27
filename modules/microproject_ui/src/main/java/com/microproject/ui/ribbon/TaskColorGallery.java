/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.event.KeyEvent;
import java.util.function.UnaryOperator;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import com.microproject.ribbon.RibbonCommandInvocation;
import com.microproject.ribbon.RibbonCommandSource;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ui.util.ColorPalette;

/** Task font/fill gallery shared by the Task tab color controls. */
final class TaskColorGallery {
	static final String AUTOMATIC_VALUE = "__automatic__";
	static final String MORE_COLORS_VALUE = "__more_colors__";
	private static final String OUTER_ESCAPE_POPUP_PROPERTY = "MicroProject.ribbon.galleryEscapePopup";
	private static final String BACKGROUND_COMMAND = "RibbonFillColor";
	private TaskColorGallery() {
	}

	static boolean supports(String commandId) {
		return BACKGROUND_COMMAND.equals(commandId) || "RibbonFontColor".equals(commandId);
	}

	static JPopupMenu createPopup(SwingRibbonModel.RibbonButton specification, RibbonCommandSource commandSource,
		UnaryOperator<String> text) {
		JPopupMenu popup = ColorPalette.createPopup(RibbonControlPopups.POPUP_NAME_PREFIX + specification.getId(),
			text, true, specification.getId(),
			(value, source) -> {
				DocumentFocusReturn.commandChosen(source);
				if (MORE_COLORS_VALUE.equals(value)) {
					Runnable completed = DocumentFocusReturn.afterModalMouseCommand(source);
					// More Colors is a modal command, not a disclosure within an open overflow group.
					MenuSelectionManager.defaultManager().clearSelectedPath();
					try { commit(commandSource, specification.getId(), source, value); }
					finally { completed.run(); }
				} else commit(commandSource, specification.getId(), source, value);
			});
		ColorPalette.content(popup).getActionMap().put(ColorPalette.DISMISS_ACTION, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				MenuElement[] selectedPath = MenuSelectionManager.defaultManager().getSelectedPath();
				int galleryIndex = -1;
				for (int index = 0; index < selectedPath.length; index++) {
					if (selectedPath[index].getComponent() == popup) {
						galleryIndex = index;
						break;
					}
				}
				int parentPathLength = galleryIndex;
				if (galleryIndex > 0 && selectedPath[galleryIndex - 1].getComponent() == popup.getInvoker()) {
					parentPathLength--;
				}
				MenuElement[] parentMenuPath = galleryIndex < 0 ? selectedPath
					: java.util.Arrays.copyOf(selectedPath, parentPathLength);
				popup.setVisible(false);
				focusInvoker(popup, parentMenuPath);
			}
		});
		followScreenTipStyle(popup);
		return popup;
	}

	/** The colour names are ScreenTips of the ribbon too; the palette also serves dialogs, so only this copy follows. */
	private static void followScreenTipStyle(java.awt.Component component) {
		if (component instanceof javax.swing.AbstractButton button && button.getToolTipText() != null) {
			String tip = button.getToolTipText();
			com.microproject.ui.menu.ShortcutHints.bind(button,
				() -> com.microproject.ui.menu.ShortcutHints.labelTip(tip));
		}
		if (component instanceof java.awt.Container container)
			for (java.awt.Component child : container.getComponents())
				followScreenTipStyle(child);
	}

	private static void focusInvoker(JPopupMenu popup, MenuElement[] parentMenuPath) {
		java.awt.Component invoker = popup.getInvoker();
		if (invoker != null) {
			SwingUtilities.invokeLater(() -> {
				if (invoker.isShowing()) {
					java.awt.Window window = SwingUtilities.getWindowAncestor(invoker);
					while (window != null && window.getOwner() != null) window = window.getOwner();
					if (window != null) window.requestFocus();
					if (parentMenuPath.length > 0 && parentMenuPath[0].getComponent() instanceof JPopupMenu outerPopup
						&& invoker instanceof JComponent focusTarget) {
						boolean previouslyFocusable = invoker.isFocusable();
						invoker.setFocusable(true);
						invoker.requestFocus();
						MenuSelectionManager.defaultManager().setSelectedPath(parentMenuPath);
						installOuterPopupEscape(focusTarget, outerPopup, popup, previouslyFocusable);
					} else if (parentMenuPath.length > 0) {
						MenuSelectionManager.defaultManager().setSelectedPath(parentMenuPath);
						if (invoker.isFocusable()) invoker.requestFocus();
					} else if (invoker.isFocusable()) {
						invoker.requestFocus();
					}
				}
			});
		}
	}

	private static void installOuterPopupEscape(JComponent focusTarget, JPopupMenu outerPopup, JPopupMenu gallery,
		boolean previouslyFocusable) {
		if (focusTarget.getClientProperty(OUTER_ESCAPE_POPUP_PROPERTY) == outerPopup) return;
		KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
		InputMap inputMap = focusTarget.getInputMap(JComponent.WHEN_FOCUSED);
		ActionMap actionMap = focusTarget.getActionMap();
		boolean hadLocalBinding = hasLocalKey(inputMap, escape);
		Object previousBinding = hadLocalBinding ? inputMap.get(escape) : null;
		String actionKey = "microproject.dismissRibbonOverflow." + gallery.getName();
		boolean hadLocalAction = hasLocalKey(actionMap, actionKey);
		Action previousAction = hadLocalAction ? actionMap.get(actionKey) : null;
		focusTarget.putClientProperty(OUTER_ESCAPE_POPUP_PROPERTY, outerPopup);
		inputMap.put(escape, actionKey);
		actionMap.put(actionKey, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				if (outerPopup.isShowing() && !gallery.isShowing()) {
					MenuSelectionManager.defaultManager().clearSelectedPath();
				}
			}
		});
		outerPopup.addPopupMenuListener(new PopupMenuListener() {
			private void restore() {
				if (focusTarget.getClientProperty(OUTER_ESCAPE_POPUP_PROPERTY) == outerPopup) {
					focusTarget.putClientProperty(OUTER_ESCAPE_POPUP_PROPERTY, null);
				}
				if (!previouslyFocusable) focusTarget.setFocusable(false);
				if (!hadLocalBinding) inputMap.remove(escape);
				else inputMap.put(escape, previousBinding);
				if (!hadLocalAction) actionMap.remove(actionKey);
				else actionMap.put(actionKey, previousAction);
				outerPopup.removePopupMenuListener(this);
			}
			@Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) { }
			@Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) { restore(); }
			@Override public void popupMenuCanceled(PopupMenuEvent event) { restore(); }
		});
	}

	private static boolean hasLocalKey(InputMap inputMap, KeyStroke key) {
		KeyStroke[] keys = inputMap.keys();
		return keys != null && java.util.Arrays.asList(keys).contains(key);
	}

	private static boolean hasLocalKey(ActionMap actionMap, Object key) {
		Object[] keys = actionMap.keys();
		return keys != null && java.util.Arrays.asList(keys).contains(key);
	}

	private static void commit(RibbonCommandSource commandSource, String commandId, Object source, String value) {
		var command = commandSource.createAction(commandId);
		if (command != null && command.isEnabled()) {
			commandSource.dispatch(new RibbonCommandInvocation(commandId,
				RibbonCommandInvocation.Origin.INPUT_CONTROL, source, value));
		}
	}
}
