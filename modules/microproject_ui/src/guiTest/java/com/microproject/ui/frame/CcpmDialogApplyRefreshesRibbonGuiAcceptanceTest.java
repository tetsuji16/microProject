/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.dialog.ResourceLevelingDialogBox;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/**
 * #2353: applying CCPM from the CCPM dialog must enable the ribbon "Clear CCPM"
 * command at once, while the modal dialog is still open, instead of waiting for
 * the window to be reactivated.
 */
class CcpmDialogApplyRefreshesRibbonGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;

	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window candidate : Window.getWindows())
				if (candidate instanceof ResourceLevelingDialogBox) candidate.dispose();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
		});
	}

	@Test
	void applyingCcpmInTheDialogEnablesClearCcpmWithoutClosingTheDialog() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for the CCPM dialog acceptance coverage.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-dialog-ribbon-gui", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("CCPM dialog ribbon refresh");
		Task a = project.createScriptedTask();
		a.setName("Task A");
		Task b = project.createScriptedTask();
		b.setName("Task B");
		DependencyService.getInstance().newDependency(a, b, DependencyType.FS, 0L, project);
		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName("CCPM Resource");
		Assignment.getInstance(a, resource, 1.0, 0);
		Assignment.getInstance(b, resource, 1.0, 0);

		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - CCPM dialog ribbon refresh", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			window.setSize(1200, 700);
			window.setLocationByPlatform(true);
			window.setVisible(true);
			manager.addProjectFrame(project);
		});
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project, "CCPM fixture project was not activated");
		DocumentFrame document = manager.getCurrentFrame();
		SwingUtilities.invokeAndWait(() -> manager.setButtonState(a, project));
		assertFalse(onEdt(() -> manager.getAction(MenuActionConstants.ACTION_CCPM_CLEAR).isEnabled()),
			"Clear CCPM must start disabled before any CCPM plan exists");

		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeLater(() -> {
			try { document.doCriticalChainDialog(); }
			catch (Throwable t) { failure.set(t); }
		});
		AtomicReference<ResourceLevelingDialogBox> dialogRef = new AtomicReference<>();
		GuiAcceptanceSupport.await(() -> {
			if (failure.get() != null) throw new IllegalStateException(failure.get());
			return onEdt(() -> {
				for (Window candidate : Window.getWindows())
					if (candidate instanceof ResourceLevelingDialogBox found && found.isShowing()) dialogRef.set(found);
				return dialogRef.get() != null;
			});
		}, "CCPM dialog did not open");
		ResourceLevelingDialogBox dialog = dialogRef.get();
		AbstractButton apply = onEdt(() -> findButton(dialog, UsabilityStrings.text("leveling.apply")));
		assertNotNull(apply, "Apply button must exist");
		GuiAcceptanceSupport.await(() -> onEdt(apply::isEnabled), "Apply must be enabled for a CCPM plan with tasks");

		SwingUtilities.invokeAndWait(apply::doClick);
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getAction(MenuActionConstants.ACTION_CCPM_CLEAR).isEnabled()),
			"Clear CCPM must be enabled right after Apply, while the dialog is still open");
		assertTrue(onEdt(dialog::isShowing), "the dialog must still be open when Clear CCPM becomes enabled");
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> task) {
		try {
			AtomicReference<T> result = new AtomicReference<>();
			SwingUtilities.invokeAndWait(() -> {
				try { result.set(task.call()); }
				catch (Exception e) { throw new IllegalStateException(e); }
			});
			return result.get();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static AbstractButton findButton(Container container, String text) {
		for (Component child : container.getComponents()) {
			if (child instanceof AbstractButton button && text.equals(button.getText())) return button;
			if (child instanceof Container nested) {
				AbstractButton button = findButton(nested, text);
				if (button != null) return button;
			}
		}
		return null;
	}
}
