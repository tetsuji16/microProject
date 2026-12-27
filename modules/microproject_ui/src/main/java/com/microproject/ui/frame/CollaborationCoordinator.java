/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;

import com.microproject.application.ProjectLoadWorkflow;
import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.util.Alert;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

/**
 * Connects each open document to its collaboration session: starts it, keeps the shared view layout,
 * and applies a change that another writer saved to the same file.
 */
final class CollaborationCoordinator {
	private static final Logger logger = Logger.getLogger(CollaborationCoordinator.class.getName());

	private final GraphicManager manager;

	CollaborationCoordinator(GraphicManager manager) {
		this.manager = manager;
	}

	void initialize(Project project) {
		initialize(project, true);
	}

	void initialize(Project project, boolean restoreSavedWorkspace) {
		if (project == null || ProjectLoadWorkflow.inspection().hasLegacyAggregateCalendars(project)) {
			return;
		}
		String fileName = project.getFileName();
		if (!CollaborationMetadataStore.isMpoCollaborationCandidate(fileName)) {
			return;
		}
		if (project.getCollaborationSession() != null) {
			DocumentFrame frame = manager.getFrameForProject(project);
			if (restoreSavedWorkspace && frame != null && project.getCollaborationWorkspace() != null) {
				frame.restoreWorkspace(project.getCollaborationWorkspace(), SavableToWorkspace.VIEW);
				project.setCollaborationWorkspace(null);
			}
			return;
		}
		CollaborationSession session = CollaborationSession.create(project, fileName, manager.getCollaborationUserKey());
		if (session == null) {
			return;
		}
		try {
			session.setExternalChangeNoticeHandler(message -> SwingUtilities.invokeLater(() -> Alert.warn(message)));
			// An AutoRecovery snapshot does not prove the original alias in this
			// process. Keep its workspace/session, but do not reload unknown data.
			if (session.getBoundProjectFileIdentity() != null)
				bindRefreshHandler(project, session, false);
			project.setCollaborationSession(session);
			project.setCollaborationWorkspace(restoreSavedWorkspace ? session.loadWorkspace() : null);
			session.start();
		} catch (RuntimeException e) {
			logger.log(java.util.logging.Level.WARNING, "Collaboration could not be initialized for " + fileName, e);
			session.stop();
			project.setCollaborationSession(null);
			project.setCollaborationWorkspace(null);
			return;
		}
		DocumentFrame frame = manager.getFrameForProject(project);
		if (frame != null && session.hasWorkspaceConflictNotice()) {
			frame.statusBar.setMessage(Messages.getString("StatusBar.WorkspaceConflict"));
		}
		if (restoreSavedWorkspace && frame != null && project.getCollaborationWorkspace() != null) {
			frame.restoreWorkspace(project.getCollaborationWorkspace(), SavableToWorkspace.VIEW);
			project.setCollaborationWorkspace(null);
		}
	}

	/** Rebinds only the exact open models restored by the explicit warm-rebuild path. */
	void rebindRestoredHandlers() {
		for (DocumentFrame frame : manager.getOpenDocumentFrames()) {
			Project project = frame.getProject();
			if (project == null || manager.getFrameForProject(project) != frame) continue;
			CollaborationSession session = project.getCollaborationSession();
			if (session != null && session.getBoundProjectFileIdentity() != null
					&& session.getBoundProjectFileIdentity().equals(project.getOpenedFileIdentity()))
				bindRefreshHandler(project, session, true);
		}
	}

	private void bindRefreshHandler(Project project, CollaborationSession session, boolean transfer) {
		CollaborationSession.ExternalProjectReloadHandler owner = new CollaborationSession.ExternalProjectReloadHandler() {
			@Override public void reload(Project changedProject) {
				SwingUtilities.invokeLater(() -> refreshFromExternalFile(changedProject, session, this));
			}
		};
		if (transfer) session.transferExternalReloadHandler(owner);
		else session.setExternalReloadHandler(owner);
		session.setExternalChangeNoticeHandler(message -> SwingUtilities.invokeLater(() -> {
			if (session.ownsExternalReloadHandler(owner) && project.getCollaborationSession() == session
					&& manager.getFrameForProject(project) != null)
				Alert.warn(message);
		}));
	}

	void persistWorkspace(Project project) {
		if (project == null) {
			return;
		}
		CollaborationSession session = project.getCollaborationSession();
		if (session == null) {
			return;
		}
		DocumentFrame frame = manager.getFrameForProject(project);
		if (frame != null) {
			WorkspaceSetting workspace = frame.createWorkspace(SavableToWorkspace.VIEW);
			project.setCollaborationWorkspace(workspace);
			boolean saved = session.saveWorkspace(workspace);
			if (session.hasWorkspaceConflictNotice()) {
				frame.statusBar.setMessage(Messages.getString("StatusBar.WorkspaceConflict"));
			} else if (saved) {
				frame.statusBar.clearMessageIfEquals(Messages.getString("StatusBar.WorkspaceConflict"));
			}
		}
	}

	void refreshFromExternalFile(Project project, CollaborationSession session,
			CollaborationSession.ExternalProjectReloadHandler reloadOwner) {
		if (project == null || session == null || project.getCollaborationSession() != session)
			return; // A queued request from a replaced or closed session has no owner.
		BooleanSupplier callbackStillOwned = () -> reloadOwner == null || session.ownsExternalReloadHandler(reloadOwner);
		if (!callbackStillOwned.getAsBoolean())
			return; // A warm handoff transfers the outstanding notification, not this callback.
		DocumentFrame ownerFrame = manager.getCurrentFrame();
		FrameManager ownerManager = manager.frameManager;
		long generation = manager.documentGeneration.current();
		OpenProjectFileIdentity source = session.getBoundProjectFileIdentity();
		String fileName = project.getFileName();
		BooleanSupplier stillOwnsRefresh = () -> callbackStillOwned.getAsBoolean()
			&& manager.frameManager == ownerManager && ownerFrame == manager.getCurrentFrame()
			&& ownerFrame != null && ownerFrame.getProject() == project && manager.documentGeneration.current() == generation
			&& project.getCollaborationSession() == session && Objects.equals(fileName, project.getFileName())
			&& Objects.equals(source, project.getOpenedFileIdentity());
		// The data read is pinned, but the existing sidecar keeps the selected
		// filename. Do not use that sidecar's locks once the alias names a different file.
		BooleanSupplier sidecarStillNamesSource = () -> source == null
			|| source.equals(OpenProjectFileIdentity.capture(fileName));
		// An active session whose document is not currently selected can retry after a frame switch.
		if (fileName == null || !stillOwnsRefresh.getAsBoolean()) {
			session.afterExternalProjectRefreshFailure();
			return;
		}
		if (!sidecarStillNamesSource.getAsBoolean()) {
			session.afterExternalProjectRefreshFailure();
			if (session.shouldWarnExternalProjectRefreshFailure())
				ownerFrame.statusBar.setMessage(Messages.getString("Message.openLocalProjectExternalRefreshDeferred"));
			return;
		}
		Set<Long> lockedTaskIds = null;
		CollaborationSession.ExternalProjectRefreshLease refreshLease = null;
		if (session != null) {
			try {
				refreshLease = session.beginExternalProjectRefresh();
				lockedTaskIds = refreshLease.getLockedTaskIds();
			} catch (RuntimeException leaseCheckFailure) {
				session.afterExternalProjectRefreshFailure();
				if (session.shouldWarnExternalProjectRefreshFailure()) {
					DocumentFrame frame = manager.getFrameForProject(project);
					if (frame != null) frame.statusBar.setMessage(Messages.getString("StatusBar.ExternalRefreshLocksUnchecked"));
				}
				logger.log(Level.FINE, "External project refresh deferred because collaboration locks could not be checked for " + fileName, leaseCheckFailure);
				return;
			}
		}
		try {
			ProjectMergeService merge = new ProjectMergeService();
			ProjectMergeService.ApplyResult result = source == null
				? merge.applyExternalTaskUpdates(project, fileName, lockedTaskIds)
				: merge.refreshOpenedMpo(project, fileName, lockedTaskIds, source,
					sidecarStillNamesSource, stillOwnsRefresh);
			if (!stillOwnsRefresh.getAsBoolean()) {
				if (callbackStillOwned.getAsBoolean() && project.getCollaborationSession() == session)
					session.afterExternalProjectRefreshFailure();
				return;
			}
			if (session != null && !result.hasLoadFailure()) {
				session.afterExternalProjectRefresh(refreshLease);
			}
			if (result.hasLoadFailure()) {
				if (session != null) {
					session.afterExternalProjectRefreshFailure();
				}
				logger.log(Level.WARNING, "External project refresh failed for " + fileName + " ("
					+ result.getLoadStatus() + ")", result.getLoadFailure());
				if (session == null || session.shouldWarnExternalProjectRefreshFailure()) {
					DocumentFrame frame = manager.getFrameForProject(project);
					if (result.getLoadStatus() == ProjectMergeService.LoadStatus.TRANSIENT_FAILURE && frame != null) {
						frame.statusBar.setMessage(Messages.getString("StatusBar.ExternalRefreshRetrying"));
					} else {
						Alert.warn(GraphicManager.loadFailureWarning("Message.externalRefreshFailed", result.getLoadStatus(), null));
					}
				}
				return;
			}
			if (result.hasChanges()) {
				manager.repaintProject(project);
			}
			DocumentFrame frame = manager.getFrameForProject(project);
			if (frame != null) {
				if (refreshLease != null && !refreshLease.getDirtyLostTaskIds().isEmpty()) {
					frame.statusBar.setMessage(Messages.getString("StatusBar.ExternalRefreshKeptUnsaved"));
				} else {
					frame.statusBar.setMessage(null);
				}
			}
		} catch (RuntimeException | Error failure) {
			if (callbackStillOwned.getAsBoolean() && project.getCollaborationSession() == session)
				session.afterExternalProjectRefreshFailure();
			throw failure;
		} finally {
			if (refreshLease != null) refreshLease.close();
		}
	}
}
