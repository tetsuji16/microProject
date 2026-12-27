/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.event.ActionEvent;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JOptionPane;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.workspace.NamedFrame;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.PrintDocumentFactory;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.util.ClassLoaderUtils;

/** Registers the commands that create, open, save, print and close documents. */
final class FileCommandActions {
	private static final Logger logger = Logger.getLogger(FileCommandActions.class.getName());

	private final GraphicManager manager;

	FileCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_NEW_PROJECT, new NewProjectAction());
		manager.actionsMap.addHandler(ACTION_NEW_MASTER_PROJECT, new NewMasterProjectAction());
		manager.actionsMap.addHandler(ACTION_OPEN_PROJECT, new OpenProjectAction());
		manager.actionsMap.addHandler(ACTION_RECENT_PROJECTS, new RecentProjectsAction());
		manager.actionsMap.addHandler(ACTION_IMPORT_MSPROJECT, new ImportMSProjectAction());
		manager.actionsMap.addHandler(ACTION_EXPORT_MSPROJECT, new ExportMSProjectAction());
		manager.actionsMap.addHandler(ACTION_SAVE_PROJECT, new SaveProjectAction());
		manager.actionsMap.addHandler(ACTION_SAVE_PROJECT_AS, new SaveProjectAsAction());
		manager.actionsMap.addHandler(ACTION_SAVE_MPO_AS, new SaveMpoAsAction());
		manager.actionsMap.addHandler(ACTION_PRINT, new PrintAction());
		manager.actionsMap.addHandler(ACTION_PRINT_PREVIEW, new PrintPreviewAction());
		manager.actionsMap.addHandler(ACTION_PDF, new PDFAction());
		manager.actionsMap.addHandler("RibbonReportGanttOutput", new ReportGanttOutputAction());
		manager.actionsMap.addHandler(ACTION_CLOSE_PROJECT, new CloseProjectAction());
	}

	private final class NewProjectAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("newProject", () -> {
				DocumentFrame current = manager.getCurrentFrame();
				Project project = current == null ? null : current.getProject();
				if (!manager.prepareDocumentSwitch(null)) return;
				manager.finishDrawingTexts();
				if (project != null && project.needsSaving()) {
					int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(),
						Messages.getString("Message.unsavedProject"),
						Messages.getString("ProjectDialog.NewProject"),
						JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
					if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) return;
					if (choice == JOptionPane.YES_OPTION) {
						manager.documentSave.saveThen(manager::doNewProjectDialog);
						return;
					}
				}
				manager.doNewProjectDialog();
			});
		}
		protected boolean allowed(boolean enable){
			DocumentFrame dframe = manager.getCurrentFrame();
			return dframe == null || !dframe.isEditingResourcePool();
		}
	}

	/** Explicit MSP-style entry point for creating a master project. */
	private final class NewMasterProjectAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("newMasterProject", manager::doNewMasterProjectDialog);
		}
		protected boolean allowed(boolean enable) {
			DocumentFrame dframe = manager.getCurrentFrame();
			return dframe == null || !dframe.isEditingResourcePool();
		}
	}

	final class OpenProjectAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("openProject", () -> {
				manager.openLocalProject();
			});
		}
		protected boolean allowed(boolean enable){
			DocumentFrame dframe = manager.getCurrentFrame();
			return dframe == null || !dframe.isEditingResourcePool();
		}
		protected boolean needsDocument() {
			return  !allowed(true); // force it to be called iff the resource pool is open
		}
	}

	private final class RecentProjectsAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			String requested = arg0 == null ? null : arg0.getActionCommand();
			if (isRecentProjectPath(requested)) {
				manager.executeExternalRibbonCommand("openProject", () -> manager.openRecentProject(requested));
			} else {
				manager.executeExternalRibbonCommand("openProject", manager.welcomeDialog::showRecentProjects);
			}
		}
		/** A Backstage row passes the project path as the command value; a normal click does not. */
		private boolean isRecentProjectPath(String value) {
			if (value == null || value.isBlank()) return false;
			try {
				return java.nio.file.Path.of(value).isAbsolute();
			} catch (RuntimeException invalidPath) {
				return false;
			}
		}
		protected boolean allowed(boolean enable){
			DocumentFrame dframe = manager.getCurrentFrame();
			return dframe == null || !dframe.isEditingResourcePool();
		}
		protected boolean needsDocument() {
			return !allowed(true);
		}
	}

	private final class ImportMSProjectAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("openProject", manager::openLocalProject);
		}
	}

	private final class ExportMSProjectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("saveAsProject", () -> manager.saveLocalProject(true));
		}
	}

	private final class SaveProjectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("saveProject", () -> manager.saveLocalProject(false));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			NamedFrame frame=manager.getCurrentFrame();
			if (frame==null) return false;
			Project project=manager.getCurrentFrame().getProject();
			if (project==null) return false;
			return true;
		}
	}

	private final class SaveProjectAsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
				Path folder = GraphicManager.saveAsFolderFromCommand(arg0 == null ? null : arg0.getActionCommand());
				manager.executeExternalRibbonCommand("saveAsProject", () -> manager.saveLocalProject(true, folder));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			NamedFrame frame=manager.getCurrentFrame();
			if (frame==null) return false;
			Project project=manager.getCurrentFrame().getProject();
			if (project==null) return false;
			return (project.isSavable());
		}
	}

	private final class PrintAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("print", () -> {
				if (manager.isDocumentActive()) print();
			});
		}
	}

	private final class PrintPreviewAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("printPreview", () -> {
				if (manager.isDocumentActive()) {
					Component c = (Component)arg0.getSource();
					Cursor cur = c.getCursor();
					c.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
					printPreview();
					c.setCursor(cur);
				}
			});
		}
	}

	private record ReportGanttPrinters(javax.print.PrintService[] services, javax.print.PrintService defaultService) { }

	private final class ReportGanttOutputAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private long request;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame target = manager.getCurrentFrame();
			if (target == null || !target.isActive() || target.getProject() == null) return;
			Project project = target.getProject();
			var view = target.getActiveTopView();
			long currentRequest = ++request;
			new javax.swing.SwingWorker<ReportGanttPrinters, Void>() {
				@Override protected ReportGanttPrinters doInBackground() {
					return new ReportGanttPrinters(
						com.microproject.ui.print.PrintDocument.lookupRealPrintServices(),
						com.microproject.ui.print.PrintDocument.lookupDefaultRealPrintService());
				}
				@Override protected void done() {
					if (request != currentRequest || GraphicManager.getInstance() != manager
							|| manager.getCurrentFrame() != target || !target.isActive() || target.getProject() != project
							|| target.getActiveTopView() != view || !manager.getContainer().isShowing()) return;
					ReportGanttPrinters printers;
					try {
						printers = get();
					} catch (InterruptedException interrupted) {
						Thread.currentThread().interrupt();
						return;
					} catch (java.util.concurrent.ExecutionException failure) {
						printers = new ReportGanttPrinters(new javax.print.PrintService[0], null);
					}
					GraphPageable document = PrintDocumentFactory.getInstance()
						.createGanttPreview(target, printers.services(), printers.defaultService());
					if (document != null) document.preview();
				}
			}.execute();
		}
	}

	private final class PDFAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("pdf", () -> {
				if (manager.isDocumentActive()) {
					Component c = (Component)arg0.getSource();
					Cursor cur = c.getCursor();
					c.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
					savePDF();
					c.setCursor(cur);
				}
			});
		}
	}

	private final class CloseProjectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("closeProject", () -> {
				if (manager.isDocumentActive()) manager.closeProject(manager.getCurrentFrame().getProject());
			});
		}
	}

	/** Saves a master through the portable MPO workflow required by issue #395. */
	private final class SaveMpoAsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("saveMpoAs", () -> {
				if (manager.isDocumentActive()) manager.saveMasterAsMpo();
			});
		}
		@Override protected boolean allowed(boolean enable) {
			if (!enable) return true;
			DocumentFrame frame = manager.getCurrentFrame();
			return frame != null && frame.getProject() != null && frame.getProject().isMaster()
				&& frame.getProject().isSavable();
		}
	}

	private void print(){
		GraphPageable document=PrintDocumentFactory.getInstance().createDocument(manager.getCurrentFrame(),true,false);
		if (document!=null) document.print();
	}

	private void printPreview(){
		GraphPageable document=PrintDocumentFactory.getInstance().createDocument(manager.getCurrentFrame(),false,false);
		if (document!=null) document.preview();
	}

	private void savePDF() {
		GraphPageable document=PrintDocumentFactory.getInstance().createDocument(manager.getCurrentFrame(),false,false);
		try {
			Class<?> generator=ClassLoaderUtils.forName("com.microproject.ui.export.ImageExport");
			generator.getMethod("export", GraphPageable.class, Component.class).invoke(null, document, manager.getContainer());
		} catch (Exception e) {
			logger.log(Level.WARNING, "Failed to export PDF", e);
		}
	}
}
