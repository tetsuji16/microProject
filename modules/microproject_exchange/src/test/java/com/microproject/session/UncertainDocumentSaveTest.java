/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.undo.DataFactoryUndoController;

/** #410: when even the way back from a failed edit fails, the file keeps the last good state. */
class UncertainDocumentSaveTest {
	@TempDir Path folder;

	@Test
	void theContentCanBeSavedElsewhereButNotOverTheFile() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("uncertain", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Good name");
		Path file = folder.resolve("plan.mpo");
		assertTrue(save(project, file, false));
		byte[] good = Files.readAllBytes(file);

		List<Object> notRefillable = Arrays.asList("a"); // stands for any object that cannot be put back
		project.getExtraFields().put("unknown", notRefillable);
		assertThrows(IllegalStateException.class, () -> project.runModelMutation(markApplied -> {
			markApplied.run();
			notRefillable.set(0, "b");
			task.setName("Half done");
			throw new IllegalStateException("the edit failed");
		}));
		project.getExtraFields().remove("unknown");
		assertTrue(project.isReadOnly());

		assertFalse(save(project, file, false));
		assertFalse(save(project, file, true));
		assertArrayEquals(good, Files.readAllBytes(file));
		assertTrue(save(project, folder.resolve("rescued.mpo"), true));
		assertArrayEquals(good, Files.readAllBytes(file));
	}

	private static boolean save(Project project, Path file, boolean saveAs) throws Exception {
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(saveAs);
		options.setFileName(file.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		CountDownLatch saved = new CountDownLatch(1);
		options.setPostSaving(ignored -> saved.countDown());
		var job = ProjectFactory.getInstance().getSaveProjectJob(project, options);
		if (job == null) return false;
		job.execute();
		return saved.await(20, TimeUnit.SECONDS);
	}
}
