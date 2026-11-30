/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.FileOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** A paste that was undone must not leave a link to a task that is not in the project: it reloads as an "External Task". */
class MpoPasteUndoRoundTripTest {
	@TempDir
	Path temp;

	private DataFactoryUndoController undo;

	private Project project() {
		undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("paste undo round trip", undo), undo);
		project.initialize(false, false);
		project.getTaskModel().getHierarchy().setNbEndVoidNodes(0);
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	@Test
	void copyPasteUndoThenSaveAndReloadKeepsTheTasksAndLinksWithoutAnExternalTask() throws Exception {
		Project project = project();
		task(project, "T1");
		NormalTask t2 = task(project, "T2");
		NormalTask t3 = task(project, "T3");
		NormalTask t4 = task(project, "T4");
		DependencyService.getInstance().newDependency(t2, t3, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(t3, t4, DependencyType.FS, 0L, this);
		DefaultNodeModel model = (DefaultNodeModel) project.getTaskModel();
		Node root = (Node) model.getHierarchy().getRoot();
		undo.clear();

		model.paste(root, model.copy(List.of(model.search(t3)), NodeModel.SILENT), 0, NodeModel.NORMAL);
		undo.undo();

		assertReloadedLikeTheOriginal(project, 4, 2);
	}

	@Test
	void cutPasteUndoUndoThenSaveAndReloadKeepsTheTasksAndLinksWithoutAnExternalTask() throws Exception {
		Project project = project();
		NormalTask summary = task(project, "Summary");
		NormalTask child = task(project, "Child");
		NormalTask after = task(project, "After");
		DefaultNodeModel model = (DefaultNodeModel) project.getTaskModel();
		Node root = (Node) model.getHierarchy().getRoot();
		model.move(model.search(summary), List.of(model.search(child)), 0, NodeModel.SILENT);
		DependencyService.getInstance().newDependency(summary, after, DependencyType.FS, 0L, this);
		undo.clear();

		model.paste(root, model.cut(List.of(model.search(summary)), NodeModel.NORMAL), 1, NodeModel.NORMAL);
		undo.undo();
		undo.undo();

		assertReloadedLikeTheOriginal(project, 3, 1);
	}

	private void assertReloadedLikeTheOriginal(Project project, int taskCount, int linkCount) throws Exception {
		Project reloaded = saveAndReload(project);
		for (Project candidate : List.of(project, reloaded)) {
			List<Task> tasks = new ArrayList<>();
			candidate.getTaskOutlineIterator().forEachRemaining(tasks::add);
			assertEquals(taskCount, tasks.size(), "task count");
			int links = 0;
			for (Task task : tasks) {
				assertFalse(task.isExternal(), task.getName() + " must not be an External Task");
				links += task.getSuccessorList().size();
			}
			assertEquals(linkCount, links, "link count");
		}
	}

	private Project saveAndReload(Project project) throws Exception {
		Path out = temp.resolve("roundtrip.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			new MpoFileImporter().saveProject(project, output);
		}
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(out.toString());
		importer.importFile();
		return importer.getProject();
	}
}
