/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import com.formdev.flatlaf.util.UIScale;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.util.FlatUiSupport;

/** The narrow column of view icons at the left edge of a document window. */
final class ViewBar extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final int BUTTON_WIDTH = 40;
	private static final int BUTTON_HEIGHT = 36;
	private static final int ICON_SIZE = 28;
	private static final int SCROLL_BAR_WIDTH = 8;

	private final transient DocumentFrame frame;
	private final transient MenuManager menus;
	private final transient ViewBarVisibility visibility;
	private final List<JToggleButton> buttons = new ArrayList<>();
	private final JPanel column = new JPanel();
	private final JScrollPane scroll;
	private final transient Runnable viewListener = this::refresh;
	private final transient Runnable visibilityListener = this::followVisibility;
	/*
	 * A view switch disables every document Action and enables it again at once. Following each
	 * step would disable the focused button and move the keyboard focus, so only the result is read.
	 */
	private final transient PropertyChangeListener enabledListener = event -> {
		if ("enabled".equals(event.getPropertyName())) SwingUtilities.invokeLater(this::refresh);
	};

	ViewBar(DocumentFrame frame, MenuManager menus, ViewBarVisibility visibility) {
		super(new BorderLayout());
		this.frame = frame;
		this.menus = menus;
		this.visibility = visibility;
		setName("viewBar");
		column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
		column.setBorder(BorderFactory.createEmptyBorder(UIScale.scale(2), UIScale.scale(2), UIScale.scale(2), UIScale.scale(2)));
		column.setBackground(ThemeColor.of(FlatUiSupport::panelBackground));
		JPopupMenu popup = createPopup();
		column.setComponentPopupMenu(popup);
		for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
			JToggleButton button = createButton(entry);
			buttons.add(button);
			column.add(button);
			column.add(Box.createVerticalStrut(UIScale.scale(2)));
		}
		scroll = new JScrollPane(column, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
				ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(BorderFactory.createEmptyBorder());
		scroll.getViewport().setBackground(ThemeColor.of(FlatUiSupport::panelBackground));
		scroll.getViewport().setInheritsPopupMenu(true);
		scroll.setInheritsPopupMenu(true);
		scroll.getVerticalScrollBar().setPreferredSize(new Dimension(UIScale.scale(SCROLL_BAR_WIDTH), 0));
		scroll.getVerticalScrollBar().setUnitIncrement(UIScale.scale(BUTTON_HEIGHT));
		setComponentPopupMenu(popup);
		add(scroll, BorderLayout.CENTER);
		setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeColor.of(FlatUiSupport::borderColor)));
		setBackground(ThemeColor.of(FlatUiSupport::panelBackground));
		// The scroll bar takes width only while the window is too short for every view.
		addComponentListener(new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) {
				revalidate();
			}
		});
		for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
			Action action = entry.action(menus);
			if (action != null) action.addPropertyChangeListener(enabledListener);
		}
		frame.addViewChangeListener(viewListener);
		visibility.addListener(visibilityListener);
		setVisible(visibility.isVisible());
		refresh();
	}

	private JToggleButton createButton(ViewCatalog.Entry entry) {
		JToggleButton button = new JToggleButton();
		button.setName("viewBar." + entry.viewId());
		String name = entry.name();
		button.setToolTipText(name);
		button.getAccessibleContext().setAccessibleName(name);
		int size = UIScale.scale(ICON_SIZE);
		button.setIcon(entry.icon(size, true));
		button.setDisabledIcon(entry.icon(size, false));
		// The active view is filled with the accent and its glyph takes the surface colour, so the
		// two keep the contrast of the accent against the surface in either theme.
		button.setSelectedIcon(entry.icon(size, FlatUiSupport::panelBackground));
		button.putClientProperty("JButton.buttonType", "toolBarButton");
		button.putClientProperty("FlatLaf.style", "toolbar.selectedBackground: $MicroProject.accentColor");
		button.setRequestFocusEnabled(false);
		button.setMargin(new java.awt.Insets(0, 0, 0, 0));
		Dimension bounds = new Dimension(UIScale.scale(BUTTON_WIDTH), UIScale.scale(BUTTON_HEIGHT));
		button.setPreferredSize(bounds);
		button.setMinimumSize(bounds);
		button.setMaximumSize(bounds);
		button.setAlignmentX(CENTER_ALIGNMENT);
		button.setInheritsPopupMenu(true);
		button.addActionListener(event -> {
			entry.show(frame, button);
			// A click toggles the button itself; the active view decides what stays lit.
			refresh();
		});
		button.addFocusListener(new FocusAdapter() {
			@Override public void focusGained(FocusEvent event) {
				column.scrollRectToVisible(button.getBounds());
			}
		});
		bind(button, KeyEvent.VK_UP, "viewBar.previous", () -> focusNeighbor(button, -1));
		bind(button, KeyEvent.VK_DOWN, "viewBar.next", () -> focusNeighbor(button, 1));
		bind(button, KeyEvent.VK_ENTER, "viewBar.show", button::doClick);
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

	private void focusNeighbor(JToggleButton from, int step) {
		neighbor(from, step).requestFocusInWindow();
	}

	/** The next enabled button above or below, wrapping around. */
	JToggleButton neighbor(JToggleButton from, int step) {
		int count = buttons.size();
		for (int i = 1; i < count; i++) {
			JToggleButton next = buttons.get(Math.floorMod(buttons.indexOf(from) + step * i, count));
			if (next.isEnabled())
				return next;
		}
		return from;
	}

	private JPopupMenu createPopup() {
		JPopupMenu popup = new JPopupMenu();
		popup.setName("viewBar.popup");
		popup.addPopupMenuListener(new PopupMenuListener() {
			@Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
				fillPopup(popup);
			}

			@Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
			}

			@Override public void popupMenuCanceled(PopupMenuEvent event) {
			}
		});
		return popup;
	}

	/** Rebuilt on every opening so that the checks and enabled states are current. */
	void fillPopup(JPopupMenu popup) {
		popup.removeAll();
		Set<String> active = frame.activeViewIds();
		for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
			JCheckBoxMenuItem item = new JCheckBoxMenuItem(entry.name(), active.contains(entry.viewId()));
			item.setName("viewBar.popup." + entry.viewId());
			Action action = entry.action(menus);
			item.setEnabled(action != null && action.isEnabled());
			item.addActionListener(event -> entry.show(frame, item));
			popup.add(item);
		}
		popup.addSeparator();
		JCheckBoxMenuItem toggle = new JCheckBoxMenuItem(MenuManager.getMenuString("RibbonViewBar.text"),
				visibility.isVisible());
		toggle.setName("viewBar.popup.toggle");
		toggle.addActionListener(event -> menus.getActionFromId(MenuActionConstants.ACTION_VIEW_BAR)
				.actionPerformed(new ActionEvent(toggle, ActionEvent.ACTION_PERFORMED, "RibbonViewBar")));
		popup.add(toggle);
	}

	private void refresh() {
		Set<String> active = frame.activeViewIds();
		List<ViewCatalog.Entry> entries = ViewCatalog.viewBar();
		for (int i = 0; i < buttons.size(); i++) {
			Action action = entries.get(i).action(menus);
			buttons.get(i).setEnabled(action != null && action.isEnabled());
			buttons.get(i).setSelected(active.contains(entries.get(i).viewId()));
		}
	}

	private void followVisibility() {
		setVisible(visibility.isVisible());
		refresh();
		frame.revalidate();
		frame.repaint();
	}

	@Override
	public Dimension getPreferredSize() {
		Dimension content = column.getPreferredSize();
		int width = content.width + getInsets().right;
		if (getHeight() > 0 && content.height > getHeight())
			width += scroll.getVerticalScrollBar().getPreferredSize().width;
		return new Dimension(width, content.height);
	}

	@Override
	public Dimension getMinimumSize() {
		return new Dimension(getPreferredSize().width, 0);
	}

	/** Detaches from the shared action and preference objects, which outlive the window. */
	void dispose() {
		for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
			Action action = entry.action(menus);
			if (action != null) action.removePropertyChangeListener(enabledListener);
		}
		frame.removeViewChangeListener(viewListener);
		visibility.removeListener(visibilityListener);
	}
}
