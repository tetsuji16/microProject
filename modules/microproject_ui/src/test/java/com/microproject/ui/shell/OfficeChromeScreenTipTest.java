/*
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
 */
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Map;
import java.util.TreeMap;

import javax.swing.AbstractButton;
import javax.swing.InputMap;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.util.WorkspaceRibbonShortcut;

/** The title bar buttons are always in sight, so their screen tips must name the shortcut (#3122). */
class OfficeChromeScreenTipTest {
	@Test
	void titleBarButtonsShowTheirShortcut() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			int ctrl = InputEvent.CTRL_DOWN_MASK;
			InputMap shortcuts = new InputMap();
			shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_S, ctrl), MenuActionConstants.ACTION_SAVE_PROJECT);
			shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrl), MenuActionConstants.ACTION_UNDO);
			shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_Y, ctrl), MenuActionConstants.ACTION_REDO);
			shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0), MenuActionConstants.ACTION_MICROPROJECT_DOCUMENTATION);
			shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_F1, ctrl), WorkspaceRibbonShortcut.ACTION_ID);
			MenuManager menus = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
			menus.setDocumentShortcuts(shortcuts);
			OfficeChromePanel chrome = new OfficeChromePanel(menus, new JPanel(), () -> { });

			Map<String, String> expected = new TreeMap<>(Map.of("RibbonTopBarSaveProject", "(Ctrl+S)",
				"RibbonTopBarUndo", "(Ctrl+Z)", "RibbonTopBarRedo", "(Ctrl+Y)",
				OfficeChromePanel.HELP_BUTTON_NAME, "(F1)", OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME, "(Ctrl+F1)"));
			Map<String, String> actual = new TreeMap<>();
			UiComponentWalker.flatten(chrome).stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> expected.containsKey(button.getName())).forEach(button -> {
					String tip = String.valueOf(button.getToolTipText());
					assertTrue(tip.startsWith("<html><b>"), button.getName() + " must use the Office form: " + tip);
					actual.put(button.getName(), tip.replaceAll("^.* (\\([^)]*\\))</b>.*$", "$1"));
				});
			assertEquals(expected, actual);
		});
	}
}
