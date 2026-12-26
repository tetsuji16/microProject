/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.i18n.Messages;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** #410: when even the way back from a failed edit fails, the file keeps the last good state. */
class UncertainDocumentSaveTest {
	@TempDir Path folder;
	private final List<Object> shown = new ArrayList<>();
	private final boolean clientSide = Environment.isClientSide();

	@BeforeEach
	void collectMessages() {
		Environment.setClientSide(true);
		Alert.setPresenter((AlertPresenter) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { AlertPresenter.class },
			(proxy, method, arguments) -> {
				if (method.getReturnType() != void.class) throw new AssertionError("unexpected question: " + arguments[0]);
				shown.add(arguments[0]);
				return null;
			}));
	}

	@AfterEach
	void restoreMessages() {
		Alert.setPresenter(null);
		Environment.setClientSide(clientSide);
	}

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
		List<Object> message = List.of(Messages.format("Message.contentUncertain", project.getName()));
		assertEquals(message, shown);

		shown.clear();
		assertFalse(save(project, file, false));
		assertEquals(message, shown);
		assertFalse(save(project, file, true));
		assertArrayEquals(good, Files.readAllBytes(file));
		assertTrue(save(project, folder.resolve("rescued.mpo"), true));
		assertArrayEquals(good, Files.readAllBytes(file));
	}

	@Test
	void aMasterWithALinkedProjectCanBeSavedElsewhereAndTheLinkedFileStays() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		Project master = projectWithTask("master"), child = projectWithTask("child");
		Path childFile = folder.resolve("child.mpo");
		assertTrue(save(child, childFile, false));
		byte[] good = Files.readAllBytes(childFile);
		master.setFileName(folder.resolve("master.mpo").toString());
		DefaultSubProj link = new DefaultSubProj(master, child.getUniqueId());
		Node row = NodeFactory.getInstance().createNode(link);
		master.addToDefaultOutline(null, row);
		ProjectFactory application = ProjectFactory.getInstance();
		for (Project open : List.of(master, child)) application.addProject(open, false, false);
		master.getSubprojectHandler().addSubproject(child, row, true, false);
		master.recalculate();
		child.setGroupDirty(true);
		failWithoutAWayBack(master);
		assertTrue(child.isContentUncertain());

		assertFalse(save(master, folder.resolve("master.mpo"), false));
		assertTrue(save(master, folder.resolve("rescued.mpo"), true));
		assertTrue(Files.size(folder.resolve("rescued.mpo")) > 0);
		assertArrayEquals(good, Files.readAllBytes(childFile));
	}

	private static Project projectWithTask(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.createScriptedTask().setName("Task of " + name);
		project.recalculate();
		return project;
	}

	private static void failWithoutAWayBack(Project project) {
		List<Object> notRefillable = Arrays.asList("a"); // stands for any object that cannot be put back
		project.getExtraFields().put("unknown", notRefillable);
		assertThrows(IllegalStateException.class, () -> project.runModelMutation(markApplied -> {
			markApplied.run();
			notRefillable.set(0, "b");
			throw new IllegalStateException("the edit failed");
		}));
		project.getExtraFields().remove("unknown");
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
