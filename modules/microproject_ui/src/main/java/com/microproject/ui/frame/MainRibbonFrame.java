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
package com.microproject.ui.frame;

import java.awt.Dimension;
import java.awt.HeadlessException;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.swing.JPanel;
import javax.swing.WindowConstants;

import com.microproject.ui.view.IconManager;
import com.microproject.ui.frame.workspace.FrameHolder;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonBackstageHost;
import com.microproject.ui.shell.WindowBoundsSupport;
import com.microproject.ui.shell.WindowShellInstaller;
import com.microproject.util.Environment;
import com.microproject.ui.util.FlatLafFrame;

public class MainRibbonFrame extends FlatLafFrame implements FrameHolder{
	private static final long serialVersionUID = -5161903673269959353L;
	/**
	 * Half of a 1920 pixel wide screen at 150% scale, and the title bar, the ribbon and a few table rows.
	 * Three windows of this height fit above each other on a 1080 pixel high screen (Arrange All).
	 */
	public static final Dimension MINIMUM_SIZE = new Dimension(640, 340);

	/**
	 * Places the window in a tile or cascade step of Arrange. On a small screen such a place is
	 * narrower or lower than {@link #MINIMUM_SIZE}; the minimum then gives way, or the windows
	 * would overlap and leave the screen. It returns when the window is large enough again.
	 */
	public void setArrangedBounds(Rectangle bounds) {
		setMinimumSize(minimumSizeFor(bounds.width, bounds.height));
		setBounds(bounds);
	}

	static Dimension minimumSizeFor(int width, int height) {
		return new Dimension(Math.min(MINIMUM_SIZE.width, width), Math.min(MINIMUM_SIZE.height, height));
	}

	protected GraphicManager graphicManager;
	private JPanel ribbonPanel;
	private Runnable windowCloseAction;
	private Runnable ribbonInstaller;

	public MainRibbonFrame(String name, String projectUrl) throws HeadlessException {
		super(name);
		setIconImage(IconManager.getImage("application.icon"));
		init();
	}

	public GraphicManager getGraphicManager() {
		return graphicManager;
	}

	public void init() {
		// Install before the frame becomes displayable. FlatLaf then delegates the
		// border, caption drag, system menu, and window controls to Windows.
		WindowShellInstaller.installOfficeRibbonShell(this);
		if (Environment.isMac()) setPreferredSize(new Dimension(1280, 768));
		else setPreferredSize(new Dimension(1024, 768));
		setMinimumSize(MINIMUM_SIZE);
		addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				if (getWidth() >= MINIMUM_SIZE.width && getHeight() >= MINIMUM_SIZE.height
						&& !MINIMUM_SIZE.equals(getMinimumSize()))
					setMinimumSize(MINIMUM_SIZE);
			}
		});
		setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE/*DISPOSE_ON_CLOSE*/);
		addWindowListener(new WindowAdapter() {
			public void windowClosing(WindowEvent e) {
				if (windowCloseAction != null)
					windowCloseAction.run();
				else if (graphicManager != null)
					graphicManager.closeApplication();
			}
		});
	}

	/** Installs a document-scoped close action for secondary windows. */
	public void setWindowCloseAction(Runnable windowCloseAction) {
		this.windowCloseAction = windowCloseAction;
	}

	public void setGraphicManager(GraphicManager graphicManager) {
		this.graphicManager = graphicManager;
		getRootPane().setTransferHandler(new ProjectFileDropTransferHandler(graphicManager));
	}

	public JPanel getRibbonPanel() {
		return ribbonPanel;
	}

	public void setRibbonPanel(JPanel ribbonPanel) {
		if (this.ribbonPanel != null) {
			getContentPane().remove(this.ribbonPanel);
		}
		this.ribbonPanel = ribbonPanel;
		if (ribbonPanel != null) {
			getContentPane().add(ribbonPanel, java.awt.BorderLayout.NORTH);
		}
		getContentPane().revalidate();
		getContentPane().repaint();
		if (graphicManager != null) graphicManager.updateRibbonContext(graphicManager.getRibbonContextViewId());
	}

	/** Remembers how to install this window's ribbon, so that {@link #rebuildRibbon()} can build it again. */
	public void setRibbonInstaller(Runnable ribbonInstaller) {
		this.ribbonInstaller = ribbonInstaller;
	}

	/**
	 * Builds this window's ribbon again from the saved customization. Keeps the selected tab when the new ribbon
	 * still has it, otherwise selects the Task tab. Must run on the event dispatch thread.
	 */
	public void rebuildRibbon() {
		if (ribbonInstaller == null || ribbonPanel == null) return;
		JPanel previousShell = ribbonPanel;
		RibbonController previous = ribbonController(ribbonPanel);
		String selected = previous == null ? null : previous.getSelectedTabId();
		ribbonInstaller.run();
		if (previous != null) previous.releaseCommandControls();
		com.microproject.ui.shell.MicroProjectShell.releaseRibbonShell(previousShell);
		RibbonController rebuilt = ribbonController(ribbonPanel);
		if (rebuilt == null) return;
		if (selected == null || !rebuilt.selectTab(selected)) rebuilt.selectTab(RibbonController.TASK_TAB_ID);
	}

	private static RibbonController ribbonController(JPanel panel) {
		return panel.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY) instanceof RibbonController ribbon
			? ribbon : null;
	}

	public void setRibbonBackstageHost(RibbonBackstageHost host) {
		if (ribbonPanel == null) return;
		Object value = ribbonPanel.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		if (value instanceof RibbonController ribbon) ribbon.setBackstageHost(host);
	}

	/** Updates view-specific tabs without rebuilding or re-registering commands. */
	public void setVisibleContextualRibbonTabs(java.util.Collection<String> tabIds) {
		if (ribbonPanel == null) return;
		Object value = ribbonPanel.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		if (value instanceof RibbonController panel) panel.setVisibleContextualTabs(tabIds);
	}

	/** Selects the document-oriented ribbon tab after a project opens. */
	public void showProjectRibbon() {
		if (ribbonPanel == null) return;
		Object value = ribbonPanel.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		if (value instanceof RibbonController panel) panel.showProjectTab();
	}

	public void setContextualRibbonTabTitles(java.util.Map<String, String> titles) {
		if (ribbonPanel == null) return;
		Object value = ribbonPanel.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		if (value instanceof RibbonController panel) panel.setContextualTabTitles(titles);
	}

	public FrameManager getFrameManager() {
		return graphicManager.getFrameManager();
	}

	public void setVisible(boolean visible){
		super.setVisible(visible);
		if (visible) WindowBoundsSupport.fitWithinUsableScreen(this);
	}
	


}
