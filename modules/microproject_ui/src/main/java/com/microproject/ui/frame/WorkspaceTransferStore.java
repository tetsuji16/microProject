/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Map;
import com.microproject.model.task.Project;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.util.SafeObjectInput;
import com.microproject.workspace.WorkspaceSetting;

/** Holds the in-memory binary workspace snapshot used while restarting the UI. */
final class WorkspaceTransferStore {
	private static final Logger logger = Logger.getLogger(WorkspaceTransferStore.class.getName());
	private record Transfer(byte[] bytes, PendingNewReceipt pendingNew) { }
	private static volatile Transfer snapshot;

	/** One owner transfer; afterward retain only the captured IDs as fail-closed tombstones. */
	static final class PendingNewReceipt {
		private final java.util.concurrent.atomic.AtomicReference<Map<Long, Project>> owners;
		private final Map<Long, Project> tombstones;

		PendingNewReceipt(Map<Long, Project> pending) {
			owners = new java.util.concurrent.atomic.AtomicReference<>(
				java.util.Collections.unmodifiableMap(new java.util.HashMap<>(pending)));
			Map<Long, Project> ids = new java.util.HashMap<>();
			for (Long id : pending.keySet()) ids.put(id, null);
			tombstones = java.util.Collections.unmodifiableMap(ids);
		}

		Map<Long, Project> claim() {
			return owners.getAndSet(tombstones);
		}
	}

	private WorkspaceTransferStore() {
	}

	static void capture(WorkspaceSetting workspace) {
		capture(workspace, Map.of());
	}

	static void capture(WorkspaceSetting workspace, Map<Long, Project> pendingNew) {
		snapshot = null;
		try {
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			try (ObjectOutputStream objectOutput = new ObjectOutputStream(output)) {
				objectOutput.writeObject(workspace);
			}
			snapshot = new Transfer(output.toByteArray(), new PendingNewReceipt(pendingNew));
		} catch (IOException exception) {
			logger.log(Level.WARNING, "Failed to encode workspace", exception);
		}
	}

	static WorkspaceSetting restore() {
		Transfer currentSnapshot = snapshot;
		if (currentSnapshot == null)
			return null;
		try (ObjectInputStream input = SafeObjectInput.create(new ByteArrayInputStream(currentSnapshot.bytes()))) {
			WorkspaceSetting workspace = (WorkspaceSetting) input.readObject();
			if (workspace instanceof GraphicManager.Workspace graphic) graphic.pendingNew = currentSnapshot.pendingNew();
			return workspace;
		} catch (IOException | ClassNotFoundException exception) {
			logger.log(Level.WARNING, "Failed to decode binary workspace", exception);
			return null;
		}
	}

	static Object getSnapshot() {
		Transfer current = snapshot;
		return current == null ? null : current.bytes();
	}

	static void clear() {
		snapshot = null;
	}
}
