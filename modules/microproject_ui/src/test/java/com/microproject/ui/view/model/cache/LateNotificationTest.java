/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** #409: a view that refreshes between a commit and its notification still announces the changed rows. */
class LateNotificationTest {
	@Test
	void theEditedRowIsStillAnnouncedAsChanged() throws Exception {
		List<String> changed = new ArrayList<>();
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				var undo = new DataFactoryUndoController();
				Project project = Project.createProject(ResourcePool.createRourcePool("p", undo), undo);
				project.initialize(false, false);
				NodeModel model = project.getTaskModel();
				List<NormalTask> tasks = new ArrayList<>();
				for (String name : List.of("Phase", "Child", "Other")) {
					NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
					task.setName(name);
					tasks.add(task);
				}
				model.indent(List.of((Node) model.search(tasks.get(1))), 1, NodeModel.NORMAL);
				var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, model);
				var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "view", null);
				cache.update();
				cache.addNodeModelListener(event -> {
					if (event.getUpdatedNodes() != null) for (Object node : event.getUpdatedNodes()) changed.add(((GraphicNode) node).getNode().toString());
				});
				Thread writer = new Thread(() -> {
					try {
						model.setFieldValue(Configuration.getFieldFromId("Field.duration"), (Node) model.search(tasks.get(2)), this,
							5L * 8 * 3600 * 1000, null, NodeModel.NORMAL);
					} catch (Exception e) { failure[0] = e; }
				});
				writer.start();
				writer.join();
				cache.changeCollapsedState((GraphicNode) cache.getGraphicNode(model.search(tasks.get(0))));
			} catch (Throwable t) { failure[0] = t; }
		});
		if (failure[0] != null) throw new AssertionError(failure[0]);
		SwingUtilities.invokeAndWait(() -> { });
		assertTrue(changed.stream().anyMatch(name -> name.contains("Other")), "changed rows: " + changed);
	}
}
