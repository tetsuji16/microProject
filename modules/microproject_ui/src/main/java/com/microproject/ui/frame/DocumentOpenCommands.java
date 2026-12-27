/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.Frame;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

import com.microproject.application.ProjectLoadWorkflow;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.persistence.ResourceMappingForm;
import com.microproject.session.FileHelper;
import com.microproject.session.LoadOptions;
import com.microproject.session.LocalSession;
import com.microproject.session.SessionFactory;
import com.microproject.util.Alert;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.UiServices;

/**
 * Opens local documents for the file chooser, launcher arguments, drag and drop, desktop file
 * associations and linked subprojects. The queue admits one desktop request at a time.
 */
final class DocumentOpenCommands {
	private final GraphicManager manager;
	private final DesktopProjectOpenQueue desktopProjectOpens = new DesktopProjectOpenQueue(this::prepareQueuedProjectOpen);

	DocumentOpenCommands(GraphicManager manager) {
		this.manager = manager;
	}

	/** Starts the queued desktop requests once the window has finished its own startup. */
	void ready() {
		onDesktopOpenThread(desktopProjectOpens::ready);
	}

	/** Stops admitting desktop requests when the window goes away. */
	void close() {
		onDesktopOpenThread(desktopProjectOpens::close);
	}

	/**
	 * Opens one local file and invokes {@code afterLoad} on the EDT after its load
	 * job has reached a terminal state.  Callers that expand a multiple-file
	 * chooser selection use this to submit the next file only after the local
	 * loader has released its single-load critical section. False means the
	 * request was rejected before submission and will not call {@code afterLoad}.
	 */
	boolean load(String fileName, boolean merge, Consumer<Object> afterLoad){
		return load(fileName, merge, afterLoad, false, OpenProjectFileIdentity.capture(fileName));
	}

	/**
	 * Opens a document and optionally permits its completion to advance the
	 * active-document generation.  A sequential multi-file open deliberately
	 * changes the current frame after each file, so using the ordinary stale
	 * completion guard would discard every callback after the first document.
	 */
	boolean load(String fileName, boolean merge, Consumer<Object> afterLoad,
			boolean completionMayFollowFrameSwitch, OpenProjectFileIdentity requestedIdentity) {
		return load(fileName, merge, afterLoad, completionMayFollowFrameSwitch, requestedIdentity, false);
	}

	private boolean load(String fileName, boolean merge, Consumer<Object> afterLoad,
			boolean completionMayFollowFrameSwitch, OpenProjectFileIdentity requestedIdentity, boolean explicitFileChooserOpen) {
		// A background load reports failures through Alert, whose default parent is
		// the last active manager.  Make this manager current before scheduling the
		// job so repeated opens from different desktop windows cannot route the
		// error dialog to a disposed window.
		manager.setMeAsLastGraphicManager();
		final long loadGeneration = manager.documentGeneration.current();
		manager.addHistory("loadLocalDocument",new Object[]{fileName,merge});
		if (fileName != null && !merge) {
			DocumentFrame existing = manager.findFrameForProjectIdentity(requestedIdentity);
			if (existing != null) {
				if (!manager.activateDocument(existing)) return false;
				manager.showDocumentRibbon();
				if (afterLoad != null)
				manager.documentGeneration.dispatchCompletion(manager.documentGeneration.current(), () -> afterLoad.accept(existing.getProject()));
				return true;
			}
		}
		if (!merge && !manager.prepareDocumentSwitch(null)) return false;
		if (fileName==null) {
			return manager.projectFactory.createProject() != null;
		} else {
			var preparation = ProjectLoadWorkflow.prepareStandaloneOpen(fileName, requestedIdentity,
					explicitFileChooserOpen, manager::getCollaborationUserKey,
					(path, identity) -> SessionFactory.getInstance().getLocalSession().registerProjectFile(path, identity));
			if (preparation instanceof ProjectLoadWorkflow.Rejected rejected) {
				String message = ProjectFactory.projectLoadFailureMessage(fileName, rejected.cause());
				SwingUtilities.invokeLater(() -> Alert.error(message));
				return false;
			}

			LoadOptions opt = ((ProjectLoadWorkflow.Prepared) preparation).options();
			opt.setEndSwingClosure(new Consumer<Object>() { public void accept(Object arg0) {
					Runnable completion = () -> {
						// Some loads intentionally survive a project-frame switch, but no
						// completion may publish into a manager that has already been closed.
						if (manager.frameManager == null)
							return;
					Object completionResult = arg0;
					try {
						manager.setMeAsLastGraphicManager();
						if (arg0 instanceof Project) {
							Project loadedProject = (Project)arg0;
							// The portfolio normally creates the document frame.  Keep the
							// standalone multi-file path resilient when that notification is
							// delivered before the frame listener is ready.
							if (!loadedProject.isOpenedAsSubproject() && manager.getFrameForProject(loadedProject) == null)
								manager.addProjectFrame(loadedProject);
							manager.collaboration.initialize(loadedProject);
							if (!merge && manager.getCurrentFrame() != manager.getFrameForProject(loadedProject))
								completionResult = null; // Loaded in background; activation was not accepted.
							if (!merge)
								MidnightCalendarWarning.warnIfWorkingTimeCrossesMidnight(fileName);
						}
					} finally {
						// Even a UI-side publication failure is a terminal open result.
						if (afterLoad != null)
							afterLoad.accept(completionResult);
					}
					};
					if (completionMayFollowFrameSwitch)
						SwingUtilities.invokeLater(completion);
					else if (!merge)
						manager.documentGeneration.dispatchOpenCompletion(loadGeneration, () -> {
							DocumentFrame current = manager.getCurrentFrame();
							return arg0 instanceof Project loaded && current != null && current.getProject() == loaded;
						}, completion);
					else
						manager.documentGeneration.dispatchCompletion(loadGeneration, completion);
				}
			});

			if (merge) opt.setResourceMapping(new ResourceMappingForm(){
				public boolean execute(){
					if (getImportedResources().size() == 0) // don't show dialog if no resources were imported
						return true;
					return manager.resourceMappingDialogCoordinator.show(this, manager.getCurrentFrame());
				}
			});
			// The asynchronous factory returns no Project at submission time.
			// This result describes admission, not whether the document eventually loaded.
			manager.projectFactory.openProject(opt);
			return true;
		}
	}

	void chooseAndOpen(){
		DocumentFrame origin = manager.getCurrentFrame();
		Frame owner = origin == null ? null : origin.dialogOwner();
		// Anchor the modal picker to the originating native document window.
		// Preserve the startup/no-document fallback used by LocalSession.
		List<String> fileNames = owner != null && owner.isShowing()
			? UiServices.getFileChooserProvider().chooseFileNames(false, null, owner)
			: SessionFactory.getInstance().getLocalSession().chooseFileNames(false, null);
		if (fileNames != null) queue(fileNames, true);
	}

	/** Used by launcher arguments and drag-and-drop. */
	void openSequentially(String[] fileNames) {
		if (fileNames != null) queue(Arrays.asList(fileNames), false);
	}

	void queue(List<String> fileNames, boolean offerLegacyRepair) {
		List<String> paths = new ArrayList<>(fileNames);
		onDesktopOpenThread(() -> desktopProjectOpens.submit(paths, offerLegacyRepair));
	}

	private static void onDesktopOpenThread(Runnable operation) {
		if (SwingUtilities.isEventDispatchThread()) operation.run();
		else SwingUtilities.invokeLater(operation);
	}

	boolean hasReceivedRequests() {
		return desktopProjectOpens.hasReceivedPaths();
	}

	private DesktopProjectOpenQueue.OpenPlan prepareQueuedProjectOpen(String fileName, boolean offerLegacyRepair) {
		OpenProjectFileIdentity identity = OpenProjectFileIdentity.capture(fileName);
		return new DesktopProjectOpenQueue.OpenPlan(
			() -> FileHelper.isMpoFile(fileName) ? manager.projectFactory.pendingFirstCloseWorkspace(identity) : null,
			completed -> startQueuedProjectOpen(fileName, offerLegacyRepair, identity, completed));
	}

	private boolean startQueuedProjectOpen(String fileName, boolean offerLegacyRepair,
			OpenProjectFileIdentity requestedIdentity, Runnable completed) {
		if (manager.cleanedUp) return false;
		DocumentFrame existing = manager.findFrameForProjectIdentity(requestedIdentity);
		if (existing != null) {
			manager.activateDocument(existing);
			return false; // Already open; no asynchronous work to await.
		}
		// Preserve the more recent explicit-chooser-only legacy sample repair route.
		if (offerLegacyRepair && LegacyCcpmDesktopRepair.offer(manager,
				new LegacyCcpmDesktopRepair.Target(fileName, requestedIdentity), target -> {
					if (manager.cleanedUp || target == null || !load(target.path(), false,
							ignored -> completed.run(), true, target.identity()))
						completed.run();
				}))
			return true;
		return load(fileName, false, ignored -> completed.run(), true, requestedIdentity, offerLegacyRepair);
	}
}
