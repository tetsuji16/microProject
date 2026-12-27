/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class WorkspaceTransferStoreTest {
	@AfterEach
	void clearSnapshot() {
		WorkspaceTransferStore.clear();
	}

	@Test
	void binarySnapshotRestoresTheExistingWorkspaceSerializationType() {
		GraphicManager.Workspace workspace = new GraphicManager.Workspace();
		HashMap<String, String> themes = new HashMap<>();
		themes.put("theme", "ocean");
		workspace.setColorThemes(themes);

		WorkspaceTransferStore.capture(workspace);

		assertInstanceOf(byte[].class, WorkspaceTransferStore.getSnapshot());
		GraphicManager.Workspace restored = assertInstanceOf(GraphicManager.Workspace.class,
			WorkspaceTransferStore.restore());
		assertEquals(themes, restored.getColorThemes());
		assertNull(restored.getFrames());
	}

	@Test
	void decodedCopiesShareOnlyOneTransientPendingOwnerReceipt() {
		var owner = com.microproject.model.task.Project.getDummy();
		GraphicManager.Workspace workspace = new GraphicManager.Workspace();
		WorkspaceTransferStore.capture(workspace, java.util.Map.of(17L, owner));
		GraphicManager.Workspace first = assertInstanceOf(GraphicManager.Workspace.class, WorkspaceTransferStore.restore());
		GraphicManager.Workspace second = assertInstanceOf(GraphicManager.Workspace.class, WorkspaceTransferStore.restore());
		org.junit.jupiter.api.Assertions.assertSame(first.pendingNew, second.pendingNew);
		org.junit.jupiter.api.Assertions.assertSame(owner, first.pendingNew.claim().get(17L));
		var tombstones = second.pendingNew.claim();
		org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(17L), tombstones.keySet());
		assertNull(tombstones.get(17L));
		org.junit.jupiter.api.Assertions.assertSame(tombstones, first.pendingNew.claim());
		WorkspaceTransferStore.clear();
		assertNull(WorkspaceTransferStore.restore());
	}

	@Test
	void missingSnapshotRestoresAsNull() {
		WorkspaceTransferStore.clear();
		assertNull(WorkspaceTransferStore.restore());
	}
}
