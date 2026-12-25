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
import java.util.List;
import java.util.Set;

import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.ScrollPaneConstants;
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
	private final transient ViewButtons views;
	private final JPanel column = new JPanel();
	private final JScrollPane scroll;
	private final transient Runnable visibilityListener = this::followVisibility;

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
		views = new ViewButtons(frame, menus, ViewCatalog.viewBar(), "viewBar.",
				ICON_SIZE, BUTTON_WIDTH, BUTTON_HEIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN);
		for (JToggleButton button : views.buttons()) {
			button.setAlignmentX(CENTER_ALIGNMENT);
			button.setInheritsPopupMenu(true);
			button.addFocusListener(new FocusAdapter() {
				@Override public void focusGained(FocusEvent event) {
					column.scrollRectToVisible(button.getBounds());
				}
			});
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
		visibility.addListener(visibilityListener);
		setVisible(visibility.isVisible());
	}

	/** The next enabled button above or below, wrapping around. */
	JToggleButton neighbor(JToggleButton from, int step) {
		return views.neighbor(from, step);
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

	private void followVisibility() {
		setVisible(visibility.isVisible());
		views.refresh();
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
		views.dispose();
		visibility.removeListener(visibilityListener);
	}
}
