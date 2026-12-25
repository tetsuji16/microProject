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
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.swing.AbstractButton;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.preference.GlobalPreferences;
import com.microproject.preference.GlobalPreferences.ScreenTipStyle;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.ShortcutHints;

/** #3123: Office's ScreenTip style applies to the ribbon, its menus and the Quick Access Toolbar. */
class ScreenTipStyleTest {
	@Test
	void theChosenStyleAppliesToExistingAndNewControlsWithoutRestart() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GlobalPreferences preferences = new GlobalPreferences();
			ScreenTipStyle original = preferences.getScreenTipStyle();
			try {
				preferences.setScreenTipStyle(ScreenTipStyle.DESCRIPTION);
				int ctrl = InputEvent.CTRL_DOWN_MASK;
				InputMap shortcuts = new InputMap();
				shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_C, ctrl), "RibbonCopy");
				shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_S, ctrl), MenuActionConstants.ACTION_SAVE_PROJECT);
				MenuManager menus = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
				menus.setDocumentShortcuts(shortcuts);
				Set<Component> controls = new LinkedHashSet<>();
				collect(menus.createRibbonPanel(MenuManager.STANDARD_RIBBON, null), controls);
				collect(new OfficeChromePanel(menus, new JPanel(), () -> { }), controls);

				AbstractButton copy = named(controls, "RibbonCopy");
				AbstractButton save = named(controls, "RibbonTopBarSaveProject");
				JMenuItem menuItem = controls.stream().filter(JMenuItem.class::isInstance).map(JMenuItem.class::cast)
					.filter(item -> !(item instanceof JMenu) && item.getToolTipText() != null
						&& item.getToolTipText().contains("<div"))
					.findFirst().orElse(null);
				assertNotNull(menuItem, "a ribbon menu item with a description");
				AbstractButton ribbonButton = controls.stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
					.filter(button -> !(button instanceof JMenuItem) && button.getActionCommand() != null
						&& button.getActionCommand().startsWith("Ribbon") && !button.getActionCommand().startsWith("RibbonTopBar")
						&& button.getToolTipText() != null && button.getToolTipText().contains("<div"))
					.findFirst().orElseThrow();
				List<AbstractButton> described = List.of(ribbonButton, menuItem);
				for (AbstractButton control : described)
					assertTrue(control.getToolTipText().contains("<div"), control.getName() + ": " + control.getToolTipText());
				assertTrue(copy.getToolTipText().contains("(Ctrl+C)"), copy.getToolTipText());

				preferences.setScreenTipStyle(ScreenTipStyle.NAME_ONLY);
				ShortcutHints.refreshScreenTips();
				for (AbstractButton control : described) {
					assertNotNull(control.getToolTipText(), control.getName());
					assertFalse(control.getToolTipText().contains("<div"), control.getName() + ": " + control.getToolTipText());
				}
				assertTrue(copy.getToolTipText().contains("(Ctrl+C)"), copy.getToolTipText());
				assertTrue(save.getToolTipText().contains("(Ctrl+S)"), save.getToolTipText());

				preferences.setScreenTipStyle(ScreenTipStyle.NONE);
				ShortcutHints.refreshScreenTips();
				assertNoTips(controls);
				for (Component control : controls) {
					if (control instanceof AbstractButton button && !(button instanceof JMenuItem)
						&& button.getIcon() != null && (button.getText() == null || button.getText().isBlank())) {
						String name = button.getAccessibleContext().getAccessibleName();
						assertTrue(name != null && !name.isBlank(), "icon-only button needs a name: " + button.getName());
					}
				}
				Set<Component> later = new LinkedHashSet<>();
				collect(menus.createRibbonPanel(MenuManager.STANDARD_RIBBON, null), later);
				collect(new OfficeChromePanel(menus, new JPanel(), () -> { }), later);
				assertNoTips(later);

				preferences.setScreenTipStyle(ScreenTipStyle.DESCRIPTION);
				ShortcutHints.refreshScreenTips();
				for (AbstractButton control : described)
					assertTrue(control.getToolTipText().contains("<div"), control.getName() + ": " + control.getToolTipText());
			} finally {
				preferences.setScreenTipStyle(original);
				ShortcutHints.refreshScreenTips();
			}
		});
	}

	/** The ribbon, the controls of the Quick Access Toolbar and their menus must all be silent. */
	private static void assertNoTips(Set<Component> controls) {
		List<String> tips = new ArrayList<>();
		for (Component component : controls) {
			if (component instanceof AbstractButton button && button.getToolTipText() != null
				// The search box is a title bar control, not a ribbon or Quick Access one.
				&& !"Search".equals(button.getToolTipText()))
				tips.add(button.getName() + "=" + button.getToolTipText());
		}
		assertEquals(List.of(), tips);
	}

	private static AbstractButton named(Set<Component> controls, String command) {
		return controls.stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> command.equals(button.getName()) || command.equals(button.getActionCommand()))
			.findFirst().orElseThrow(() -> new AssertionError("missing " + command));
	}

	/** Components plus the menus that are not children until they open. */
	private static void collect(Component component, Set<Component> found) {
		if (component == null || !found.add(component))
			return;
		if (component instanceof Container container)
			for (Component child : container.getComponents())
				collect(child, found);
		if (component instanceof JMenu menu)
			collect(menu.getPopupMenu(), found);
		if (component instanceof JComponent swing
			&& swing.getClientProperty("MicroProject.ribbon.controlMenu") instanceof JPopupMenu popup)
			collect(popup, found);
	}
}
