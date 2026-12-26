/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.undo.DataFactoryUndoController;

/** #411: the filter, sort and group of a view belong to its own document, whatever other windows show. */
class ViewProjectionIsolationTest {
	@Test
	void sortingTheResourceSheetOfOneProjectLeavesTheOtherProjectAlone() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ResourcePool firstPool = pool("first");
			ResourcePool secondPool = pool("second");
			var firstReference = NodeModelCacheFactory.createResourceNodeModelCache(firstPool, firstPool.getResourceOutline());
			var secondReference = NodeModelCacheFactory.createResourceNodeModelCache(secondPool, secondPool.getResourceOutline());
			try {
				ResourceView first = new ResourceView(firstReference, firstPool.getResourceOutline(), firstPool, false, false);
				ResourceView second = new ResourceView(secondReference, secondPool.getResourceOutline(), secondPool, false, false);
				assertEquals(List.of("Bravo", "Alpha", "Charlie"), names(second.getCache()));

				first.applySortOrder("Field.name", true);
				secondReference.update();
				assertEquals(List.of("Alpha", "Bravo", "Charlie"), names(first.getCache()));
				assertEquals(List.of("Bravo", "Alpha", "Charlie"), names(second.getCache()),
					"the resource sheet of another project keeps its own order");
			} finally {
				firstReference.close();
				secondReference.close();
			}
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"Resources", "Network", "TaskUsageDetail", "ResourceUsageDetail", "WBS", "RBS",
		"TaskReport", "ResourceReport", "TaskInformation.Assignments"})
	void everyViewOwnsItsFilterSortAndGroup(String viewName) {
		Project project = Project.createProject(pool("shared"), new DataFactoryUndoController());
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		try {
			ViewTransformer first = transformer(reference, viewName);
			ViewTransformer second = transformer(reference, viewName);
			assertNotSame(first, second);
			first.setUserFilterId("Filter.CriticalTasks");
			first.setHideSummaryTasks(true);
			assertEquals(ViewTransformer.FILTER_NONE_ID, second.getUserFilterId());
			assertEquals(false, second.isHideSummaryTasks());
			assertEquals(ViewTransformer.FILTER_NONE_ID, transformer(reference, viewName).getUserFilterId(),
				"a view opened later starts without the filter of another window");
		} finally {
			reference.close();
		}
	}

	private static ViewTransformer transformer(ReferenceNodeModelCache reference, String viewName) {
		return ((ViewNodeModelCache) NodeModelCacheFactory.getInstance().createFilteredCache(reference, viewName, null))
			.getViewTransformer();
	}

	private static ResourcePool pool(String name) {
		ResourcePool pool = ResourcePool.createRourcePool(name, new DataFactoryUndoController());
		pool.setLocal(true);
		for (String resource : List.of("Bravo", "Alpha", "Charlie")) pool.createScriptedResource().setName(resource);
		return pool;
	}

	private static List<String> names(NodeModelCache cache) {
		List<String> names = new ArrayList<>();
		for (var node : cache.getVisibleNodes().getProjectionIndex().nodes())
			if (node.getNode().getImpl() instanceof Resource resource) names.add(resource.getName());
		return names;
	}
}
