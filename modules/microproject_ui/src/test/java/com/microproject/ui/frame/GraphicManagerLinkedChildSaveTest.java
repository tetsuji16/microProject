/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.FutureTask;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.ProjectFilePolicies;
import com.microproject.application.ProjectPortCoordinator;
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
		assertReloaded(child, file);
	}

	@Test
	void mpoChildIsWrittenDirectly(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("child.mpo");
		Project child = dirtyProject(file);
		assertTrue(save(child));
		assertTrue(Files.size(file) > 0);
		assertFalse(child.needsSaving());
		assertReloaded(child, file);
	}

	@Test
	void refusedTargetsAndWriteFailuresRetainTheEdit(@TempDir Path directory) throws Exception {
		for (String name : new String[] { "child.mpp", "child.xlsx", "child.pod" }) {
			Path file = Files.writeString(directory.resolve(name), "original");
			Project child = dirtyProject(file);
			assertFalse(save(child));
			assertTrue(child.needsSaving());
			assertEquals("original", Files.readString(file));
		}
		Project blank = dirtyProject(Path.of(""));
		assertFalse(save(blank));
		assertTrue(blank.needsSaving());

		Path parent = Files.writeString(directory.resolve("not-a-directory"), "original");
		Project blocked = dirtyProject(parent.resolve("child.mpo"));
		assertFalse(save(blocked));
		assertTrue(blocked.needsSaving());
		assertEquals("original", Files.readString(parent));
	}

	private static void assertReloaded(Project child, Path file) {
		var loaded = new ProjectPortCoordinator().importProject(ProjectFilePolicies.resolveLoadImporter(file.toString()), file);
		assertTrue(loaded.succeeded(), () -> loaded.diagnostics().toString());
		var expected = child.getTaskOutlineIterator().next();
		var actual = loaded.value().getTaskOutlineIterator().next();
		assertEquals(expected.getUniqueId(), actual.getUniqueId());
		assertEquals(expected.getName(), actual.getName());
	}

	/** the file is the last good state when a failed edit could not be taken back. */
	@Test
	void aChildThatCouldNotBeRestoredKeepsItsFile(@TempDir Path directory) throws Exception {
		for (String name : List.of("child.mpo", "child.xml")) {
			Path file = directory.resolve(name);
			Project child = dirtyProject(file);
			assertTrue(save(child));
			byte[] good = Files.readAllBytes(file);
			child.setGroupDirty(true);
			List<Object> notRefillable = Arrays.asList("a"); // stands for any object that cannot be put back
			child.getExtraFields().put("unknown", notRefillable);
			assertThrows(IllegalStateException.class, () -> child.runModelMutation(markApplied -> {
				markApplied.run();
				notRefillable.set(0, "b");
				throw new IllegalStateException("the edit failed");
			}));
			child.getExtraFields().remove("unknown");
			assertTrue(child.isContentUncertain());
			((NormalTask) child.getTaskList().get(0)).setName("Half done");

			assertFalse(save(child));
			assertArrayEquals(good, Files.readAllBytes(file));
			var port = new ProjectPortCoordinator();
			String importer = ProjectFilePolicies.resolveSaveImporter(file.toString());
			assertFalse(port.saveProject(importer, child, file).succeeded());
			assertArrayEquals(good, Files.readAllBytes(file));
			assertTrue(port.saveProject(importer, child, directory.resolve("rescued-" + name)).succeeded());
		}
	}

	private static boolean save(Project child) throws Exception {
		GraphicManager manager = new GraphicManager(new JPanel());
		try {
			Method method = GraphicManager.class.getDeclaredMethod("saveLinkedSubproject", Project.class);
			method.setAccessible(true);
			return assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
				var result = new FutureTask<Boolean>(() -> (boolean) method.invoke(manager, child));
				SwingUtilities.invokeAndWait(result);
				return result.get();
			});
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
