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

import java.awt.BorderLayout;
import java.awt.Window;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.frame.MainRibbonFrame;

/**
 * Builds shell chrome while leaving action orchestration in GraphicManager.
 */
public final class MicroProjectShell {
	private MicroProjectShell() {
	}

	public static void installRibbonShell(MainRibbonFrame frame, MenuManager menuManager, Runnable helpAction) {
		installRibbonShell(frame, menuManager, helpAction, AutoSaveControl.DISABLED);
	}

	public static void installRibbonShell(MainRibbonFrame frame, MenuManager menuManager, Runnable helpAction,
		AutoSaveControl autoSaveControl) {
		frame.setRibbonInstaller(() -> installRibbonShell(frame, menuManager, helpAction, autoSaveControl));
		JPanel ribbonPanel = menuManager.createRibbonPanel(MenuManager.STANDARD_RIBBON, helpAction);
		if (ribbonPanel == null) {
			ribbonPanel = new JPanel(new BorderLayout());
		}
		Object controller = ribbonPanel.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		if (controller instanceof RibbonController ribbon) {
			ribbon.setRibbonDisplayMode(RibbonDisplayPreferences.load());
			ribbon.addRibbonDisplayModeListener(RibbonDisplayPreferences::save);
		}
		JPanel shell = new OfficeChromePanel(frame, menuManager, ribbonPanel, helpAction, autoSaveControl);
		// MainRibbonFrame owns the outer Office chrome. Preserve the contextual-tab
		// controller on that host instead of forcing the frame to know its child layout.
		shell.putClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY,
			ribbonPanel.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY));
		frame.setRibbonPanel(shell);
		frame.setRibbonBackstageHost(new OfficeBackstageHost(frame,
			((OfficeChromePanel)shell).getHeaderComponent()));
	}

	/**
	 * Rebuilds the ribbon of every open document window from the saved {@link RibbonDisplayPreferences#loadRibbonCustomization()
	 * customization}. Call it after saving a customization. It may be called from any thread; the work runs on the
	 * event dispatch thread. Each window keeps its selected tab if the new ribbon still has it, otherwise it shows Task.
	 */
	public static void rebuildOpenRibbons() {
		if (SwingUtilities.isEventDispatchThread()) {
			for (Window window : Window.getWindows()) {
				if (window instanceof MainRibbonFrame ribbonFrame && ribbonFrame.isDisplayable()) ribbonFrame.rebuildRibbon();
			}
		} else {
			SwingUtilities.invokeLater(MicroProjectShell::rebuildOpenRibbons);
		}
	}

	/** Disposes a shell panel built by {@link #installRibbonShell}. */
	public static void releaseRibbonShell(JPanel shell) {
		if (shell instanceof OfficeChromePanel chrome) chrome.dispose();
	}
}
