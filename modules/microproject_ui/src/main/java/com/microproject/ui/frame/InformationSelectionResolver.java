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
package com.microproject.ui.frame;

import java.util.List;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.ui.view.spreadsheet.SpreadSheet;

/** Captures one frame's selection without committing an edit or changing focus. */
final class InformationSelectionResolver {
	private InformationSelectionResolver() {}

	enum InformationTargetKind { TASK, RESOURCE, PROJECT }
	enum InformationSelectionKind { NONE, TASK, RESOURCE, ASSIGNMENT, PROJECT, OTHER, MULTIPLE, HEADER }

	/** Immutable target snapshot shared by every Information entry route. */
	record InformationTarget(InformationTargetKind kind, Task task,
			Resource resource, Project project, boolean assignmentResourcesTab) {
		static InformationTarget task(Task task, boolean assignmentResourcesTab) {
			return new InformationTarget(InformationTargetKind.TASK, task, null, null,
				assignmentResourcesTab);
		}
		static InformationTarget resource(Resource resource) {
			return new InformationTarget(InformationTargetKind.RESOURCE, null, resource,
				null, false);
		}
		static InformationTarget project(Project project) {
			return new InformationTarget(InformationTargetKind.PROJECT, null, null, project,
				false);
		}
	}

	/** Immutable, typed view of the one selection used by both enablement and dispatch. */
	record InformationSelection(InformationSelectionKind kind, Task task,
			Resource resource, Assignment assignment, Project project) {
		static InformationSelection empty(InformationSelectionKind kind) {
			return new InformationSelection(kind, null, null, null, null);
		}
		static InformationSelection of(Object impl) {
			if (impl instanceof Task task)
				return new InformationSelection(InformationSelectionKind.TASK, task, null, null, null);
			if (impl instanceof Resource resource)
				return new InformationSelection(InformationSelectionKind.RESOURCE, null, resource, null, null);
			if (impl instanceof Assignment assignment)
				return new InformationSelection(InformationSelectionKind.ASSIGNMENT, null, null, assignment, null);
			if (impl instanceof Project project)
				return new InformationSelection(InformationSelectionKind.PROJECT, null, null, null, project);
			return empty(InformationSelectionKind.OTHER);
		}
		InformationTarget targetFor(boolean allowProject, boolean allowTask, boolean allowResource,
				boolean taskMode, boolean resourceMode) {
			return switch (kind) {
			case TASK -> allowTask ? InformationTarget.task(task, false) : null;
			case ASSIGNMENT -> {
				if (allowTask && taskMode)
					yield InformationTarget.task(assignment.getTask(), true);
				if (allowResource && resourceMode)
					yield InformationTarget.resource(assignment.getResource());
				yield null;
			}
			case RESOURCE -> allowResource ? InformationTarget.resource(resource) : null;
			case PROJECT -> allowProject ? InformationTarget.project(project) : null;
			default -> null;
			};
		}
	}

	static InformationSelection snapshot(DocumentFrame frame) {
		if (frame == null)
			return InformationSelection.empty(InformationSelectionKind.NONE);
		SpreadSheet activeSheet = frame.getActiveSpreadSheet();
		if (activeSheet != null && activeSheet.isHeaderColumnSelectionActive())
			return InformationSelection.empty(InformationSelectionKind.HEADER);
		if (activeSheet != null && activeSheet.getSelectedRows().length > 0) {
			List<com.microproject.node.Node> activeSelection = activeSheet.getSelectedNodes();
			if (activeSelection == null || activeSelection.isEmpty())
				return InformationSelection.empty(InformationSelectionKind.NONE);
			if (activeSelection.size() != 1)
				return InformationSelection.empty(InformationSelectionKind.MULTIPLE);
			Object impl = activeSelection.get(0).getImpl();
			if (impl instanceof Task) {
				List<com.microproject.node.Node> selectedTasks = frame.getSelectedTaskNodes(false, false);
				if (selectedTasks.size() != 1 || selectedTasks.get(0).getImpl() != impl)
					return InformationSelection.empty(InformationSelectionKind.NONE);
			}
			return InformationSelection.of(impl);
		}
		List<?> nodes = frame.getSelectedNodes(false);
		if (nodes == null || nodes.isEmpty())
			return InformationSelection.empty(InformationSelectionKind.NONE);
		if (nodes.size() != 1)
			return InformationSelection.empty(InformationSelectionKind.MULTIPLE);
		if (!(nodes.get(0) instanceof Node node))
			return InformationSelection.empty(InformationSelectionKind.NONE);
		return InformationSelection.of(node.getImpl());
	}
}
