/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.*;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.*;
import java.awt.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.ResourceBundle;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;

class PortfolioGuiAcceptanceTest {
	@Test void projectRibbonOpensReadOnlyOverviewAndRestoresAfterClose() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Portfolio-GUI",undo),undo);
		project.initialize(false,false); project.setName("Portfolio-Physical");
		var task = project.createScriptedTask(); task.setName("Portfolio delivery");
		try (var app = GuiProjectWindow.open(project)) {
			app.activate();
			SwingUtilities.invokeAndWait(() -> {
				var factory = app.manager().getProjectFactory();
				var known = new java.util.ArrayList<Project>();
				factory.getPortfolio().forProjects(known::add);
				if (known.stream().noneMatch(p -> p == project)) factory.addProject(project,false,false);
				project.getUndoController().clear(); project.setDirty(false); project.setGroupDirty(false);
			});
			long before=onEdt(task::getStart);
			String title=ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ProjectRibbonTask.title");
			var tab = onEdt(() -> find(app.window(), AbstractButton.class, b -> title.equals(b.getText())));
			assertNotNull(tab, title);
			click(app.robot(),screenBounds(tab));
			GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "Project tab");
			var command=RibbonGuiSupport.findVisibleOrExpand(app.robot(),app.window(),"RibbonProjectsDialog");
			click(app.robot(),screenBounds(command));
			GuiAcceptanceSupport.await(() -> onEdt(() -> showing()!=null), "Projects dialog");
			ProjectsDialog dialog=onEdt(PortfolioGuiAcceptanceTest::showing);
			try {
				var tabs=onEdt(() -> find(dialog,JTabbedPane.class,t -> t.indexOfTab(PortfolioOverview.text("title"))>=0));
				assertNotNull(tabs);
				clickTab(app.robot(),tabs,PortfolioOverview.text("title"));
				JTable tasks=onEdt(() -> find(dialog,JTable.class,t -> "Portfolio.tasks".equals(t.getName())));
				assertNotNull(tasks);
				assertTrue(onEdt(() -> java.util.stream.IntStream.range(0,tasks.getRowCount())
					.anyMatch(i -> "Portfolio delivery".equals(tasks.getValueAt(i,2)))));
				screenshot(app.robot(),dialog,"tasks");
				var views=onEdt(() -> find(dialog,JTabbedPane.class,t -> t.indexOfTab(PortfolioOverview.text("load"))>=0));
				clickTab(app.robot(),views,PortfolioOverview.text("load"));
				assertNotNull(onEdt(() -> find(dialog,JTable.class,t -> "Portfolio.load".equals(t.getName()))));
				clickTab(app.robot(),views,PortfolioOverview.text("links"));
				assertNotNull(onEdt(() -> find(dialog,JTable.class,t -> "Portfolio.links".equals(t.getName()))));
				app.robot().keyPress(java.awt.event.KeyEvent.VK_ESCAPE); app.robot().keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "Esc closes overview");
				click(app.robot(),screenBounds(command));
				GuiAcceptanceSupport.await(() -> onEdt(dialog::isShowing), "Reopen overview");
				assertNotNull(onEdt(() -> find(dialog,JTable.class,t -> "Portfolio.links".equals(t.getName()))));
				assertEquals(before,onEdt(task::getStart).longValue()); assertFalse(onEdt(project::needsSaving));
				assertFalse(onEdt(undo::canUndo));
			} finally { SwingUtilities.invokeAndWait(dialog::dispose); }
		} finally { project.dispose(); }
	}
	private static ProjectsDialog showing() {
		return Arrays.stream(Window.getWindows()).filter(ProjectsDialog.class::isInstance).map(ProjectsDialog.class::cast)
			.filter(Window::isShowing).findFirst().orElse(null);
	}
	private static void clickTab(Robot r,JTabbedPane tabs,String title) throws Exception {
		int index=onEdt(()->tabs.indexOfTab(title)); assertTrue(index>=0);
		Rectangle bounds=onEdt(()->{var box=tabs.getBoundsAt(index); Point pos=tabs.getLocationOnScreen(); box.translate(pos.x,pos.y);return box;});
		click(r,bounds); GuiAcceptanceSupport.await(()->onEdt(tabs::getSelectedIndex)==index,title);
	}
	private static <T extends Component> T find(Component root,Class<T> type,java.util.function.Predicate<T> predicate) {
		if (!root.isShowing()) return null;
		if (type.isInstance(root) && predicate.test(type.cast(root))) return type.cast(root);
		if (root instanceof Container parent) for (Component child:parent.getComponents()) {
			T match=find(child,type,predicate); if (match!=null) return match;
		}
		return null;
	}
	private static void screenshot(Robot r,Window w,String name) throws Exception {
		var dir=Path.of(System.getProperty("microproject.gui.artifacts.dir","build/guiTest-artifacts"),"issue-4068");
		Files.createDirectories(dir);
		ImageIO.write(r.createScreenCapture(screenBounds(w)),"png",dir.resolve(name+".png").toFile());
	}
}
