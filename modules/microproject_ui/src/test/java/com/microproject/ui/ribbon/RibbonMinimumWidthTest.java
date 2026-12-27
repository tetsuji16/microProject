/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;

/** Every tab and command stays reachable in the narrowest main window (#3132). */
class RibbonMinimumWidthTest {
	private static final int WIDE = 4000;

	@Test
	void everyTabAndCommandIsReachableAtTheMinimumWidth() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JPanel host = MenuManager.getInstance(MenuActionMapSupport.noopActionMap())
				.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
			ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
			int checked = 0;
			for (String contextual : MenuDefinitionSupport.ribbonTaskIds()) {
				if (!MenuDefinitionSupport.menuInternalBundle().containsKey(contextual + ".contextual")) continue;
				ribbon.setVisibleContextualTabs(Set.of(contextual));

				Map<String, Set<String>> wide = commandsByTab(host, ribbon, WIDE);
				Map<String, Set<String>> narrow = commandsByTab(host, ribbon, MainRibbonFrame.MINIMUM_SIZE.width);

				assertTrue(wide.size() >= 6 && wide.values().stream().mapToInt(Set::size).sum() > 100, "commands: " + wide);
				assertTrue(wide.containsKey(contextual), contextual + " is not shown");
				checked++;
				for (String tab : wide.keySet()) assertEquals(wide.get(tab), narrow.get(tab), tab);
			}
			assertTrue(checked > 1, "contextual tabs: " + checked);
		});
	}

	/** The commands that a user can reach on each tab: shown, or in the menu of a shown group button. */
	private static Map<String, Set<String>> commandsByTab(JPanel host, ModernRibbonPanel ribbon, int width) {
		host.setSize(width, host.getPreferredSize().height);
		layOut(host);
		List<String> tabs = new ArrayList<>();
		boolean overflow = false;
		for (Component component : descendants(host)) {
			if (!(component instanceof JComponent button) || !button.isVisible()) continue;
			if (Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_PROPERTY))) overflow = true;
			if (button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) instanceof String id) tabs.add(id);
		}
		assertTrue(tabs.size() >= 8 || overflow, "hidden tabs need the overflow menu at width " + width + ": " + tabs);
		Map<String, Set<String>> commands = new TreeMap<>();
		for (String tab : tabs) {
			if (tab.equals("FileRibbonTask")) continue;
			ribbon.selectTab(tab);
			layOut(host);
			commands.put(tab, reachableCommands(host, tab + " at width " + width));
		}
		return commands;
	}

	private static Set<String> reachableCommands(JPanel host, String where) {
		Set<String> commands = new TreeSet<>();
		boolean arrows = false;
		boolean needsArrows = false;
		for (Component component : descendants(host)) {
			if (!isVisibleIn(component, host)) continue;
			if (component instanceof JScrollPane scroll && scroll.getViewport().getView() != null)
				needsArrows |= scroll.getViewport().getView().getPreferredSize().width > scroll.getViewport().getWidth();
			if (!(component instanceof AbstractButton button)) continue;
			arrows |= Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.SCROLL_NEXT_PROPERTY));
			if (button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) != null) continue;
			addCommands(commands, button);
		}
		assertTrue(arrows || !needsArrows, "groups are cut off without arrows on " + where);
		return commands;
	}

	/** Adds the command of a button and, for a button that opens collapsed commands, those in its menu. */
	private static void addCommands(Set<String> commands, AbstractButton button) {
		if (button.getActionCommand() != null && button.getActionCommand().startsWith("Ribbon"))
			commands.add(button.getActionCommand());
		if (button.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup)
			for (Component item : descendants(popup))
				if (item instanceof AbstractButton collapsed) addCommands(commands, collapsed);
	}

	private static boolean isVisibleIn(Component component, Component root) {
		for (Component current = component; current != null && current != root; current = current.getParent())
			if (!current.isVisible()) return false;
		return true;
	}

	private static List<Component> descendants(Component root) {
		List<Component> all = new ArrayList<>();
		collect(root, all);
		return all;
	}

	private static void collect(Component component, List<Component> all) {
		all.add(component);
		if (component instanceof Container container)
			for (Component child : container.getComponents()) collect(child, all);
	}

	/** Without a window nothing validates on its own; collapsing groups takes a few passes to settle. */
	private static void layOut(Container root) {
		for (int pass = 0; pass < 4; pass++) layOutOnce(root);
	}

	private static void layOutOnce(Container container) {
		container.doLayout();
		for (Component child : container.getComponents())
			if (child instanceof Container nested) layOutOnce(nested);
	}
}
