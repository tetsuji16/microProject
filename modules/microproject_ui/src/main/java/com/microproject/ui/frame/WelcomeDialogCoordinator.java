/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import com.microproject.preference.ConfigurationFile;
import com.microproject.ui.dialog.WelcomeDialog;

/** Shows the welcome dialog and starts what the user picks there: a new, existing, recent or template project. */
final class WelcomeDialogCoordinator {
	private final GraphicManager manager;

	WelcomeDialogCoordinator(GraphicManager manager) {
		this.manager = manager;
	}

	/** The first dialog of a window that opened no document. */
	void showAtStartup() {
		// A preset project replaces the dialog.
		String preloadProject=ConfigurationFile.getProperty("preLoadProject");
		if (preloadProject!=null){
			manager.loadLocalDocument(preloadProject,false);
			return;
		}

		show(false);
	}

	void showRecentProjects() {
		show(true);
	}

	private void show(boolean focusRecentProjects) {
		WelcomeDialog instance = focusRecentProjects
			? WelcomeDialog.getRecentProjectsInstance(manager.getFrame(),manager.getMenuManager())
			: WelcomeDialog.getInstance(manager.getFrame(),manager.getMenuManager());
		if (instance.doModal()) {
			manager.waitInitialization();
			if (instance.getForm().isCreateProject())
				manager.doNewProjectDialog();
			else if (instance.getForm().isOpenProject()){
				manager.openLocalProject();
			}else if (instance.getForm().getRecentPath() != null) {
				manager.loadLocalDocument(instance.getForm().getRecentPath(), false);
			}else if (instance.getForm().getTemplateId() != null) {
				manager.newDocument.createFromTemplate(instance.getForm().getTemplateId());
			}
		}
	}
}
