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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ObjectStreamClass;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.Action;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Portfolio;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.testsupport.HeadlessDialogPanels;
import com.microproject.undo.DataFactoryUndoController;

class ProjectsDialogPortfolioBehaviorTest {

	private GraphicManager graphicManager;
	private Project project;
	private ProjectView projectView;

	private void createGraphicManager() {
		graphicManager = new GraphicManager(new JPanel());
		HeadlessDialogPanels.set(graphicManager, "projectFactory", ProjectFactory.createInstance());
	}

	@AfterEach
	void cleanUp() throws Exception {
		if (projectView != null) {
			ProjectView view = projectView;
			SwingUtilities.invokeAndWait(view::cleanUp);
		}

		if (project != null && graphicManager != null) {
			Portfolio portfolio = graphicManager.getProjectFactory().getPortfolio();
			NodeModel model = portfolio.getNodeModel();
			Node root = (Node) model.getRoot();
			for (Node child : model.getChildren(root)) {
				if (child.getImpl() == project) {
					model.remove(child, NodeModel.SILENT);
					break;
				}
			}
			project.getResourcePool().removeProject(project);
		}

		if (graphicManager != null) {
			graphicManager.cleanUp();
		}
	}

	@Test
	void dialogShowsPortfolioProjectsThroughProjectView() throws Exception {
		createGraphicManager();
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("ProjectsDialog Test Pool", undoController);
		resourcePool.setLocal(true);
		project = Project.createProject(resourcePool, undoController);
		project.setName("ProjectsDialog Portfolio Project");
		graphicManager.getProjectFactory().addProject(project, false, false);
		Portfolio portfolio = graphicManager.getProjectFactory().getPortfolio();
		ProjectsDialog dialog = HeadlessDialogPanels.allocate(ProjectsDialog.class);
		HeadlessDialogPanels.set(dialog, "graphicManager", graphicManager);

		AtomicReference<ProjectView> contentReference = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			var tabs = (javax.swing.JTabbedPane) dialog.createContentPanel();
			contentReference.set((ProjectView) tabs.getSelectedComponent());
			tabs.setSelectedIndex(1);
			assertTrue(tabs.getSelectedComponent() instanceof PortfolioOverview);
		});
		ProjectView content = contentReference.get();
		projectView = content;

		assertSame(portfolio, content.document);
		assertSame(portfolio.getNodeModel(), content.getCache().getModel());
		assertTrue(containsProject(content.getCache().getModel(), project),
				"ProjectsDialog must show projects from its live Portfolio");
	}

	@Test
	void backstageOpenAndRecentRoutesRemainSeparateFromProjectsDialog() throws Exception {
		createGraphicManager();
		Action openProject = graphicManager.getAction(MenuActionConstants.ACTION_OPEN_PROJECT);
		Action recentProjects = graphicManager.getAction(MenuActionConstants.ACTION_RECENT_PROJECTS);
		Action projectsDialog = graphicManager.getAction(MenuActionConstants.ACTION_PROJECTS_DIALOG);

		assertEquals("OpenProjectAction", openProject.getClass().getSimpleName());
		assertEquals("RecentProjectsAction", recentProjects.getClass().getSimpleName());
		assertEquals("ProjectsDialogAction", projectsDialog.getClass().getSimpleName());
	}

	@Test
	void serializedIdentityAndFieldsRemainStable() {
		ObjectStreamClass descriptor = ObjectStreamClass.lookup(ProjectsDialog.class);

		assertEquals("com.microproject.ui.view.views.ProjectsDialog", ProjectsDialog.class.getName());
		assertEquals(1234142818258607810L, descriptor.getSerialVersionUID());
		assertArrayEquals(new String[] {
				"graphicManager:com.microproject.ui.frame.GraphicManager",
				"projectView:com.microproject.ui.view.views.ProjectView"
			},
			java.util.Arrays.stream(descriptor.getFields())
				.map(field -> field.getName() + ":" + field.getType().getName())
				.toArray(String[]::new));
	}

	private static boolean containsProject(NodeModel model, Project expected) {
		Node root = (Node) model.getRoot();
		for (Node child : model.getChildren(root)) {
			if (child.getImpl() == expected) {
				return true;
			}
		}
		return false;
	}

}
