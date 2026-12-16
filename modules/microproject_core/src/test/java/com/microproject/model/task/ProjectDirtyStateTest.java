/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class ProjectDirtyStateTest {
	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("dirty", undo), undo);
		project.initialize(false, false);
		return project;
	}

	@Test
	void conditionalSavePublishesCleanStateOutsideTheModelBarrier() {
		Project project = newProject();
		project.setDirty(true);
		var published = new java.util.concurrent.atomic.AtomicInteger();
		project.addProjectListener(new ProjectListener() {
			@Override public void nameChanged(ProjectEvent event) { }
			@Override public void groupDirtyChanged(ProjectEvent event) {
				assertFalse(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
				assertFalse(project.needsSaving());
				published.incrementAndGet();
			}
		});

		assertFalse(project.markSavedIfCurrent(() -> false));
		assertTrue(project.needsSaving());
		org.junit.jupiter.api.Assertions.assertEquals(0, published.get());

		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			assertTrue(project.markSavedIfCurrent(() -> {
				assertTrue(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
				return true;
			}));
			assertFalse(project.needsSaving());
			org.junit.jupiter.api.Assertions.assertEquals(0, published.get());
		});
		org.junit.jupiter.api.Assertions.assertEquals(1, published.get());
	}

	@Test
	void authoredReportPresetChangesNeedSavingButNoOpsDoNot() {
		Project project = newProject();
		project.markSaved();
		project.putCustomReportPreset("Weekly", "template=table");
		assertTrue(project.needsSaving(), "new preset");

		project.markSaved();
		project.putCustomReportPreset("Weekly", "template=table");
		project.removeCustomReportPreset("Missing");
		assertFalse(project.needsSaving(), "unchanged preset and missing removal");

		project.putCustomReportPreset("Weekly", "template=chart");
		assertTrue(project.needsSaving(), "replacement");

		project.markSaved();
		project.removeCustomReportPreset("Weekly");
		assertTrue(project.needsSaving(), "deletion");
		assertTrue(project.getCustomReportPresets().isEmpty());
	}

	@Test
	void restoreReturnsBothFlagsToTheCapturedState() {
		Project project = newProject();
		project.markSaved();
		assertFalse(project.needsSaving());
		Project.DirtyState clean = project.captureDirtyState();

		project.setDirty(true);
		assertTrue(project.needsSaving());
		project.restoreDirtyState(clean);
		assertFalse(project.isDirty());
		assertFalse(project.needsSaving(), "setDirty(false) alone would have left the group flag set");

		project.setDirty(true);
		Project.DirtyState edited = project.captureDirtyState();
		project.markSaved();
		assertFalse(project.needsSaving());
		project.restoreDirtyState(edited);
		assertTrue(project.needsSaving());
	}
}
