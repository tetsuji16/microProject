/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import javax.swing.JPanel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/** Linked-child saves during Refresh run on the EDT and must never use the generic save job. */
class GraphicManagerLinkedChildSaveTest {
	@Test
	void podChildIsRefusedWithoutSchedulingASaveJob(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("child.pod");
		Project child = dirtyProject(file);
		assertFalse(save(child), "POD cannot be saved in place");
		assertFalse(Files.exists(file), "a refused save must not write the POD file");
		assertTrue(child.needsSaving(), "in-memory edits must be retained");
	}

	@Test
	void xmlChildIsWrittenDirectlyAndMarkedSaved(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("child.xml");
		Project child = dirtyProject(file);
		assertTrue(save(child), "XML child must be saved without the generic job");
		assertTrue(Files.size(file) > 0);
		assertFalse(child.needsSaving());
	}

	@Test
	void mpoChildIsWrittenDirectly(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("child.mpo");
		Project child = dirtyProject(file);
		assertTrue(save(child));
		assertTrue(Files.size(file) > 0);
		assertFalse(child.needsSaving());
	}

	private static boolean save(Project child) throws Exception {
		GraphicManager manager = new GraphicManager(new JPanel());
		try {
			Method method = GraphicManager.class.getDeclaredMethod("saveLinkedSubproject", Project.class);
			method.setAccessible(true);
			return assertTimeoutPreemptively(Duration.ofSeconds(30), () -> (boolean) method.invoke(manager, child));
		} finally {
			manager.cleanUp();
		}
	}

	private static Project dirtyProject(Path file) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("linked-save-test", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("edited child task");
		project.recalculate();
		project.setFileName(file.toString());
		project.setGroupDirty(true);
		return project;
	}
}
