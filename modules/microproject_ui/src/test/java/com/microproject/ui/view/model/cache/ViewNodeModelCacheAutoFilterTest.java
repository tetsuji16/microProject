/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.field.Field;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.configuration.Configuration;

/** AutoFilter in a task view: the task order is fixed and assignment rows stay with their task (#3424). */
class ViewNodeModelCacheAutoFilterTest {
	@Test
	void tasksCannotBeReorderedWhileAnAutoFilterHidesRows() {
		Fixture f = new Fixture(transform -> { });
		GraphicNode third = f.row("A3");
		assertTrue(f.cache.canMoveNodes(List.of(third), -1), "movable without a filter");

		f.filter("A1", "A3");
		third = f.row("A3");

		assertFalse(f.cache.isTaskOrderEditable(), "indent and outdent are refused by the same rule");
		assertFalse(f.cache.canMoveNodes(List.of(third), -1));
		assertFalse(f.cache.moveNodes(List.of(third), -1));
		assertFalse(f.cache.relocateNodes(List.of(third), f.row("A1").getNode(), false), "drag");
		assertEquals(List.of("A1", "A2", "A3"), f.modelOrder());
	}

	@ParameterizedTest
	@ValueSource(strings = {"outline", "summaries hidden", "sorted without outline"})
	void assignmentRowsOfKeptTasksStay(String view) {
		Fixture f = new Fixture(transform -> {
			if (view.equals("sorted without outline"))
				transform.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", false)), false));
		});
		if (view.equals("summaries hidden"))
			f.transformer.setHideSummaryTasks(true);

		f.filter("A1", "A3");

		List<String> rows = f.rows();
		for (String task : List.of("A1", "A3"))
			assertEquals("Worker on " + task, rows.get(rows.indexOf(task) + 1), rows.toString());
		assertFalse(rows.contains("A2") || rows.contains("Worker on A2"), rows.toString());
	}

	private static final class Fixture {
		private final Project project;
		private final ViewNodeModelCache cache;
		private ViewTransformer transformer;

		Fixture(Consumer<ViewTransformer> arrange) {
			var undo = new DataFactoryUndoController();
			project = Project.createProject(ResourcePool.createRourcePool("auto-filter", undo), undo);
			project.initialize(false, false);
			Resource worker = project.getResourcePool().newResourceInstance();
			worker.setName("Worker");
			for (String name : List.of("A1", "A2", "A3")) {
				NormalTask task = project.createScriptedTask();
				task.setName(name);
				project.connectTask(task);
				project.getTaskOutlines().addToAll(task, null);
				AssignmentService.getInstance().newAssignment(task, worker, 1.0D, 0L, this);
			}
			project.recalculate();
			cache = (ViewNodeModelCache) NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "auto-filter",
				value -> {
					transformer = (ViewTransformer) value;
					arrange.accept(transformer);
				});
			cache.update();
		}

		void filter(String... names) {
			ColumnValueFilter filter = new ColumnValueFilter(Configuration.getFieldFromId("Field.name"));
			filter.setAcceptedValues(List.of(names), false, false);
			transformer.setColumnFilter(filter);
			cache.update();
		}

		private String name(GraphicNode node) {
			Object impl = node.getNode().getImpl();
			if (impl instanceof Assignment assignment)
				return "Worker on " + assignment.getTask().getName();
			return impl instanceof NormalTask task ? task.getName() : "";
		}

		List<String> rows() {
			return java.util.stream.IntStream.range(0, cache.getSize())
				.mapToObj(row -> name((GraphicNode) cache.getElementAt(row))).toList();
		}

		GraphicNode row(String name) {
			for (int row = 0; row < cache.getSize(); row++)
				if (name((GraphicNode) cache.getElementAt(row)).equals(name))
					return (GraphicNode) cache.getElementAt(row);
			throw new AssertionError(name + " is not shown in " + rows());
		}

		List<String> modelOrder() {
			return project.getTaskOutlines().getDefaultOutline().getHierarchy().getChildren(null).stream()
				.map(node -> ((Node) node).getImpl()).filter(NormalTask.class::isInstance)
				.map(impl -> ((NormalTask) impl).getName()).toList();
		}
	}
}
