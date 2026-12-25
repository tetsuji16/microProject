/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import com.formdev.flatlaf.util.UIScale;

import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.util.FlatUiSupport;

/**
 * One toggle button per view, lit while its view is shown. The View Bar and the status bar
 * build their buttons here, so both switch views and follow the active view in the same way.
 */
final class ViewButtons {
	private final transient DocumentFrame frame;
	private final transient MenuManager menus;
	private final List<ViewCatalog.Entry> entries;
	private final List<JToggleButton> buttons = new ArrayList<>();
	private final transient Runnable viewListener = this::refresh;
	/*
	 * A view switch disables every document Action and enables it again at once. Following each
	 * step would disable the focused button and move the keyboard focus, so only the result is read.
	 */
	private final transient PropertyChangeListener enabledListener = event -> {
		if ("enabled".equals(event.getPropertyName())) SwingUtilities.invokeLater(this::refresh);
	};

	/**
	 * @param prefix the component name of each button is {@code prefix + viewId}
	 * @param previousKey the arrow key that moves the focus to the previous button
	 * @param nextKey the arrow key that moves the focus to the next button
	 */
	ViewButtons(DocumentFrame frame, MenuManager menus, List<ViewCatalog.Entry> entries, String prefix,
			int iconSize, int width, int height, int previousKey, int nextKey) {
		this.frame = frame;
		this.menus = menus;
		this.entries = entries;
		for (ViewCatalog.Entry entry : entries) {
			JToggleButton button = createButton(entry, prefix, UIScale.scale(iconSize),
					new Dimension(UIScale.scale(width), UIScale.scale(height)));
			bind(button, previousKey, "viewButtons.previous", () -> neighbor(button, -1).requestFocusInWindow());
			bind(button, nextKey, "viewButtons.next", () -> neighbor(button, 1).requestFocusInWindow());
			bind(button, KeyEvent.VK_ENTER, "viewButtons.show", button::doClick);
			buttons.add(button);
			Action action = entry.action(menus);
			if (action != null) action.addPropertyChangeListener(enabledListener);
		}
		frame.addViewChangeListener(viewListener);
		refresh();
	}

	private JToggleButton createButton(ViewCatalog.Entry entry, String prefix, int size, Dimension bounds) {
		JToggleButton button = new JToggleButton();
		button.setName(prefix + entry.viewId());
		String name = entry.name();
		button.setToolTipText(name);
		button.getAccessibleContext().setAccessibleName(name);
		button.setIcon(entry.icon(size, true));
		button.setDisabledIcon(entry.icon(size, false));
		// The active view is filled with the accent and its glyph takes the surface colour, so the
		// two keep the contrast of the accent against the surface in either theme.
		button.setSelectedIcon(entry.icon(size, FlatUiSupport::panelBackground));
		button.putClientProperty("JButton.buttonType", "toolBarButton");
		button.putClientProperty("FlatLaf.style", "toolbar.selectedBackground: $MicroProject.accentColor");
		// A mouse click keeps the focus in the view; Tab still reaches the button.
		button.setRequestFocusEnabled(false);
		button.setMargin(new java.awt.Insets(0, 0, 0, 0));
		button.setPreferredSize(bounds);
		button.setMinimumSize(bounds);
		button.setMaximumSize(bounds);
		button.addActionListener(event -> {
			entry.show(frame, button);
			// A click toggles the button itself; the active view decides what stays lit.
			refresh();
		});
		return button;
	}

	private static void bind(JToggleButton button, int key, String name, Runnable task) {
		button.getInputMap().put(KeyStroke.getKeyStroke(key, 0), name);
		button.getActionMap().put(name, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				task.run();
			}
		});
	}

	List<JToggleButton> buttons() {
		return buttons;
	}

	/** The next enabled button before or after, wrapping around. */
	JToggleButton neighbor(JToggleButton from, int step) {
		int count = buttons.size();
		for (int i = 1; i < count; i++) {
			JToggleButton next = buttons.get(Math.floorMod(buttons.indexOf(from) + step * i, count));
			if (next.isEnabled())
				return next;
		}
		return from;
	}

	void refresh() {
		Set<String> active = frame.activeViewIds();
		for (int i = 0; i < buttons.size(); i++) {
			Action action = entries.get(i).action(menus);
			buttons.get(i).setEnabled(action != null && action.isEnabled());
			buttons.get(i).setSelected(active.contains(entries.get(i).viewId()));
		}
	}

	/** Detaches from the shared action objects, which outlive the window. */
	void dispose() {
		for (ViewCatalog.Entry entry : entries) {
			Action action = entry.action(menus);
			if (action != null) action.removePropertyChangeListener(enabledListener);
		}
		frame.removeViewChangeListener(viewListener);
	}
}
