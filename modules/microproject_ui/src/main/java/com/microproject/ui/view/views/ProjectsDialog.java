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
package com.microproject.ui.view.views;

import java.awt.Dimension;

import javax.swing.JComponent;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Portfolio;
import com.microproject.ui.dialog.AbstractDialog;
import com.microproject.ui.dialog.ButtonPanel;
import com.microproject.ui.frame.GraphicManager;

public class ProjectsDialog extends AbstractDialog {
	private static final long serialVersionUID = 1234142818258607810L;

	private static ProjectsDialog instance = null;
	private GraphicManager graphicManager = null;
	private ProjectView projectView;
	private transient PortfolioOverview overview;

	public static void show(GraphicManager graphicManager) {
		if (instance == null || !instance.isDisplayable() || instance.graphicManager != graphicManager) {
			if (instance != null) instance.dispose();
			instance = new ProjectsDialog(graphicManager);
			instance.setPreferredSize(new Dimension(800, 250));
			instance.pack();
			instance.setModal(false);
		}
		instance.setLocationRelativeTo(graphicManager.getFrame());
		instance.setVisible(true);
	}

	/** A modeless overview must never retain the unmasked names after the document's privacy command. */
	public static void refreshVisibleOverview() {
		if (instance != null && instance.overview != null && instance.overview.isShowing())
			instance.overview.refresh();
	}

	@Override public void dispose() {
		if (projectView != null) {
			projectView.cleanUp();
			projectView = null;
		}
		super.dispose();
	}

	private ProjectsDialog(GraphicManager graphicManager) {
		super(graphicManager.getFrame(), Messages.getString("File.projects"), false);
		this.graphicManager = graphicManager;
	}

	@Override
	public JComponent createContentPanel() {
		Portfolio portfolio = graphicManager.getProjectFactory().getPortfolio();
		projectView = new ProjectView(portfolio.getNodeModel(), portfolio);
		overview = new PortfolioOverview(portfolio);
		var tabs = new javax.swing.JTabbedPane();
		tabs.addTab(Messages.getString("File.projects"), projectView);
		tabs.addTab(PortfolioOverview.text("title"), overview);
		overview.addHierarchyListener(e -> {
			if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && overview.isShowing())
				overview.refresh();
		});
		return tabs;
	}

	@Override
	public ButtonPanel createButtonPanel() {
		return null;
	}
}

