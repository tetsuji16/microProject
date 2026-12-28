/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.io.File;
import java.util.List;

import javax.swing.JOptionPane;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.util.Alert;

/** Registers the commands for linked subprojects and shared resource pools. */
final class LinkedProjectCommandActions {
	private final GraphicManager manager;
	private boolean doingOpenDialog = false;

	LinkedProjectCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_INSERT_PROJECT, new InsertProjectAction());
		manager.actionsMap.addHandler(ACTION_REFRESH_SUBPROJECTS, new RefreshSubprojectsAction());
		manager.actionsMap.addHandler(ACTION_OPEN_SUBPROJECT, new OpenSubprojectAction());
		manager.actionsMap.addHandler(ACTION_REMOVE_SUBPROJECT, new RemoveSubprojectAction());
		manager.actionsMap.addHandler(ACTION_USE_RESOURCE_POOL, new UseResourcePoolAction());
		manager.actionsMap.addHandler(ACTION_CREATE_RESOURCE_POOL, new CreateResourcePoolAction());
		manager.actionsMap.addHandler(ACTION_REFRESH_RESOURCE_POOL, new RefreshResourcePoolAction());
	}

	private void doInsertProjectDialog() {
		if (doingOpenDialog) return;
		DocumentFrame frame = manager.getCurrentFrame();
		Project project = frame == null ? null : frame.getProject();
		if (project == null || GraphicManager.refuseExternalAttachment(project)) return;
		doingOpenDialog = true;
		try {
			manager.finishAnyOperations();
			new LinkedSubprojectCommands(manager).insertFiles(frame, project);
		} finally {
			doingOpenDialog = false;
		}
	}

	final class InsertProjectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.executeExternalRibbonCommand("insertProject", () -> doInsertProjectDialog());
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	/**
	 * Makes the active project a sharer of another saved project already open in
	 * this desktop.  Requiring both documents to be saved prevents a reference
	 * that cannot be restored after reopening either project.
	 */
	private final class UseResourcePoolAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive() || !manager.isDocumentWritable()) return;
			Project sharer = manager.getCurrentFrame().getProject();
			if (GraphicManager.refuseExternalAttachment(sharer)) return;
			List<Project> candidates = manager.getOpenProjects().stream()
				.filter(project -> project != sharer && project.getFileName() != null && !project.getFileName().isBlank())
				.toList();
			if (candidates.isEmpty()) {
				Alert.warn(Messages.getString("SharedResourcePool.noSavedPool"));
				return;
			}
			List<PoolChoice> choices = candidates.stream().map(PoolChoice::new).toList();
			PoolChoice selected = (PoolChoice) JOptionPane.showInputDialog(manager.getFrame(),
				Messages.getString("SharedResourcePool.choosePool"), Messages.getString("SharedResourcePool.title"),
				JOptionPane.PLAIN_MESSAGE, null, choices.toArray(), choices.get(0));
			if (selected == null) return;
			Project poolProject = selected.project();
			ResourcePool sourcePool = sharer.getResourcePool(), targetPool = poolProject.getResourcePool();
			if (sharer.isDirty() || poolProject.isDirty()) {
				Alert.warn(Messages.getString("SharedResourcePool.saveBeforeUse"));
				return;
			}
			Object policy = JOptionPane.showInputDialog(manager.getFrame(), Messages.getString("SharedResourcePool.choosePrecedence"),
				Messages.getString("SharedResourcePool.title"), JOptionPane.PLAIN_MESSAGE, null,
				new String[] { Messages.getString("SharedResourcePool.poolPrecedence"), Messages.getString("SharedResourcePool.sharerPrecedence") },
				Messages.getString("SharedResourcePool.poolPrecedence"));
			if (policy == null || GraphicManager.refuseExternalAttachment(sharer)) return;
			PoolChangeAdmission admission = preparePoolChange(manager, sharer, poolProject, sourcePool, targetPool);
			if (admission == PoolChangeAdmission.SAVE_REQUIRED) Alert.warn(Messages.getString("SharedResourcePool.saveBeforeUse"));
			if (admission == PoolChangeAdmission.SOURCE_POOL_IN_USE) Alert.warn(Messages.getString("SharedResourcePool.sourcePoolInUse"));
			if (admission == PoolChangeAdmission.AMBIGUOUS_IDENTITIES) Alert.warn(Messages.getString("SharedResourcePool.ambiguousIdentities"));
			if (admission == PoolChangeAdmission.READ_ONLY_OWNER) Alert.warn(Messages.getString("SharedResourcePool.readOnlyOwner"));
			if (admission != PoolChangeAdmission.READY) return;
			SharedResourcePoolService.ConflictPolicy conflictPolicy = Messages.getString("SharedResourcePool.sharerPrecedence").equals(policy)
				? SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE : SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE;
			var result = SharedResourcePoolService.getInstance().shareIfCurrent(sharer, poolProject, sourcePool, targetPool, conflictPolicy);
			if (result == SharedResourcePoolService.ShareAdmission.SOURCE_POOL_IN_USE)
				Alert.warn(Messages.getString("SharedResourcePool.sourcePoolInUse"));
			if (result == SharedResourcePoolService.ShareAdmission.AMBIGUOUS_IDENTITIES)
				Alert.warn(Messages.getString("SharedResourcePool.ambiguousIdentities"));
			if (result == SharedResourcePoolService.ShareAdmission.READ_ONLY_OWNER)
				Alert.warn(Messages.getString("SharedResourcePool.readOnlyOwner"));
			if (result == SharedResourcePoolService.ShareAdmission.SAVE_REQUIRED)
				Alert.warn(Messages.getString("SharedResourcePool.saveBeforeUse"));
			if (result == SharedResourcePoolService.ShareAdmission.READY) sharer.setDirty(true);
		}
	}

	/** Creates the independent document that will become a saved shared resource pool. */
	private final class CreateResourcePoolAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			manager.newDocument.createResourcePool();
			Alert.warn(Messages.getString("Message.resourcePoolSaveFirst"));
		}
	}

	private record PoolChoice(Project project) {
		@Override public String toString() {
			String name = project.getName();
			return (name == null || name.isBlank() ? "(unnamed resource pool)" : name)
				+ " — " + new File(project.getFileName()).getName();
		}
	}

	/** Resolves a persisted pool link only after both open documents are saved. */
	private final class RefreshResourcePoolAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive() || !manager.isDocumentWritable()) return;
			Project sharer = manager.getCurrentFrame().getProject();
			if (sharer.getSharedResourcePoolFile() == null) {
				Alert.warn(Messages.getString("SharedResourcePool.noReference"));
				return;
			}
			Project poolProject = manager.getOpenProjects().stream().filter(project -> project != sharer)
				.filter(project -> SharedResourcePoolService.getInstance().isPoolReference(sharer, project)).findFirst().orElse(null);
			if (poolProject == null) {
				Alert.warn(Messages.getString("SharedResourcePool.poolNotOpen"));
				return;
			}
			ResourcePool sourcePool = sharer.getResourcePool(), targetPool = poolProject.getResourcePool();
			PoolChangeAdmission admission = preparePoolChange(manager, sharer, poolProject, sourcePool, targetPool);
			if (admission == PoolChangeAdmission.SAVE_REQUIRED) Alert.warn(Messages.getString("SharedResourcePool.saveBeforeRefresh"));
			if (admission == PoolChangeAdmission.SOURCE_POOL_IN_USE) Alert.warn(Messages.getString("SharedResourcePool.sourcePoolInUse"));
			if (admission == PoolChangeAdmission.AMBIGUOUS_IDENTITIES) Alert.warn(Messages.getString("SharedResourcePool.ambiguousIdentities"));
			if (admission == PoolChangeAdmission.READ_ONLY_OWNER) Alert.warn(Messages.getString("SharedResourcePool.readOnlyOwner"));
			if (admission != PoolChangeAdmission.READY) return;
			var result = SharedResourcePoolService.getInstance().shareIfCurrent(sharer, poolProject, sourcePool, targetPool,
				sharer.isResourcePoolTakesPrecedence()
				? SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE : SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE);
			if (result == SharedResourcePoolService.ShareAdmission.SOURCE_POOL_IN_USE)
				Alert.warn(Messages.getString("SharedResourcePool.sourcePoolInUse"));
			if (result == SharedResourcePoolService.ShareAdmission.AMBIGUOUS_IDENTITIES)
				Alert.warn(Messages.getString("SharedResourcePool.ambiguousIdentities"));
			if (result == SharedResourcePoolService.ShareAdmission.READ_ONLY_OWNER)
				Alert.warn(Messages.getString("SharedResourcePool.readOnlyOwner"));
			if (result == SharedResourcePoolService.ShareAdmission.SAVE_REQUIRED)
				Alert.warn(Messages.getString("SharedResourcePool.saveBeforeRefresh"));
		}
	}

	enum PoolChangeAdmission { READY, REFUSED, SAVE_REQUIRED, SOURCE_POOL_IN_USE, AMBIGUOUS_IDENTITIES, READ_ONLY_OWNER }

	/**
	 * A pool binding moves resources under live editors. Settle the exact affected owners
	 * before the model replaces their rows, and repeat the saved-document check afterwards.
	 */
	static PoolChangeAdmission preparePoolChange(GraphicManager manager, Project sharer, Project poolProject,
			ResourcePool sourcePool, ResourcePool targetPool) {
		DocumentFrame origin = manager.getFrameForProject(sharer);
		DocumentFrame target = manager.getFrameForProject(poolProject);
		if (origin == null || target == null || manager.getCurrentFrame() != origin
				|| sharer.getResourcePool() != sourcePool || poolProject.getResourcePool() != targetPool)
			return PoolChangeAdmission.REFUSED;
		var poolAdmission = SharedResourcePoolService.getInstance().checkShare(sharer, poolProject, sourcePool, targetPool);
		if (poolAdmission == SharedResourcePoolService.ShareAdmission.SOURCE_POOL_IN_USE)
			return PoolChangeAdmission.SOURCE_POOL_IN_USE;
		if (poolAdmission == SharedResourcePoolService.ShareAdmission.AMBIGUOUS_IDENTITIES)
			return PoolChangeAdmission.AMBIGUOUS_IDENTITIES;
		if (poolAdmission == SharedResourcePoolService.ShareAdmission.READ_ONLY_OWNER)
			return PoolChangeAdmission.READ_ONLY_OWNER;
		if (poolAdmission != SharedResourcePoolService.ShareAdmission.READY) return PoolChangeAdmission.REFUSED;
		var affected = affectedPoolFrames(manager, sourcePool, targetPool);
		for (var entry : affected.entrySet()) {
			DocumentFrame frame = entry.getKey();
			if (frame.getProject() != entry.getValue() || !frame.finishInformationEdit()
					|| frame.getProject() != entry.getValue() || !frame.commitOpenCellEntries())
				return PoolChangeAdmission.REFUSED;
		}
		if (manager.getCurrentFrame() != origin || origin.getProject() != sharer || target.getProject() != poolProject
				|| manager.getFrameForProject(sharer) != origin || manager.getFrameForProject(poolProject) != target
				|| sharer.getResourcePool() != sourcePool || poolProject.getResourcePool() != targetPool
				|| !manager.isDocumentWritable() || GraphicManager.refuseExternalAttachment(sharer))
			return PoolChangeAdmission.REFUSED;
		var currentFrames = affectedPoolFrames(manager, sourcePool, targetPool);
		if (currentFrames.size() != affected.size()) return PoolChangeAdmission.REFUSED;
		for (var entry : affected.entrySet()) {
			Project owner = entry.getValue();
			if (currentFrames.get(entry.getKey()) != owner) return PoolChangeAdmission.REFUSED;
			if (entry.getKey().getProject() != owner
					|| owner.getResourcePool() != sourcePool && owner.getResourcePool() != targetPool)
				return PoolChangeAdmission.REFUSED;
			if (owner.isDirty() || owner.needsSaving()) return PoolChangeAdmission.SAVE_REQUIRED;
		}
		return PoolChangeAdmission.READY;
	}

	private static java.util.IdentityHashMap<DocumentFrame, Project> affectedPoolFrames(GraphicManager manager,
			ResourcePool sourcePool, ResourcePool targetPool) {
		var candidates = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<GraphicManager, Boolean>());
		candidates.add(manager);
		candidates.addAll(GraphicManager.getGraphicManagers());
		var affected = new java.util.IdentityHashMap<DocumentFrame, Project>();
		for (GraphicManager candidate : candidates)
			for (DocumentFrame frame : candidate.getOpenDocumentFrames()) {
				Project owner = frame.getProject();
				if (owner != null && (owner.getResourcePool() == sourcePool || owner.getResourcePool() == targetPool))
					affected.put(frame, owner);
			}
		return affected;
	}

	/** Refreshes all links in the active master without changing the active document. */
	private final class RefreshSubprojectsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.refreshLinkedSubprojects();
		}
	}

	/** Opens the selected master-project reference as its own document, if needed. */
	final class OpenSubprojectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			SubProj reference = manager.selectedSubprojectReference();
			if (reference != null) manager.activateSubproject(reference);
		}
	}

	/** Removes only the selected reference; the linked project file is never deleted. */
	final class RemoveSubprojectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentWritable()) return;
			SubProj reference = manager.selectedSubprojectReference();
			if (reference != null) manager.removeLinkedSubproject(reference);
		}
		@Override protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentWritable();
		}
	}
}
