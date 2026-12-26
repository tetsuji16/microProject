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
package com.microproject.undo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.model.NodeModel;

/** Several entries made through one node model that must all be accepted, or change nothing (#3361, #3389). */
public final class AllOrNothingEdit {
	private AllOrNothingEdit() {
	}

	public static boolean apply(NodeModel model, BooleanSupplier changes) {
		if (model.getDataFactory() instanceof Project project)
			return applyAsCommand(project, changes);
		UndoController controller = model.getUndoController();
		EditSupport editSupport = controller == null ? null : controller.getEditSupport();
		if (editSupport == null)
			return changes.getAsBoolean();
		// Writing the old values back marks them as changed again: the flags are put back separately.
		List<Runnable> dirtyFlags = captureDirtyFlags(model.getDataFactory());
		boolean applied = false;
		try {
			applied = editSupport.applyAllOrNothing(changes);
			return applied;
		} finally {
			if (!applied)
				dirtyFlags.forEach(Runnable::run);
		}
	}

	/** One command of the project: a refusal takes everything back before any view hears of it (#410). */
	private static boolean applyAsCommand(Project project, BooleanSupplier changes) {
		try {
			return project.runModelCommand(markApplied -> {
				markApplied.run();
				if (!changes.getAsBoolean())
					throw new Refusal();
				return Boolean.TRUE;
			}, Boolean.TRUE::equals, unchanged -> Boolean.TRUE);
		} catch (Refusal refused) {
			return false;
		}
	}

	/** Ends the command of a refused entry; the caller already has the reason. */
	private static final class Refusal extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Refusal() {
			super("a refused entry", null, false, false);
		}
	}

	private static List<Runnable> captureDirtyFlags(Object document) {
		List<Runnable> restores = new ArrayList<>();
		if (document instanceof ResourcePool pool) {
			for (Object value : pool.getResourceList()) {
				if (value instanceof ResourceImpl resource) {
					boolean dirty = resource.isDirty();
					restores.add(() -> resource.setDirty(dirty));
				}
			}
			for (Project project : pool.getProjects()) capture(project, restores);
			boolean groupDirty = pool.isGroupDirty();
			restores.add(() -> pool.setGroupDirty(groupDirty));
		}
		return restores;
	}

	private static void capture(Project project, List<Runnable> restores) {
		for (Task task : project.getTaskList()) {
			// A dirty assignment marks its task again, so the task flag is put back after its assignments.
			boolean dirty = task.isDirty();
			if (task instanceof com.microproject.model.task.NormalTask normal) {
				for (Object value : normal.getAssignments()) {
					Assignment assignment = (Assignment) value;
					boolean assignmentDirty = assignment.isDirty();
					restores.add(() -> assignment.setDirty(assignmentDirty));
				}
			}
			restores.add(() -> task.setDirty(dirty));
		}
		Project.DirtyState state = project.captureDirtyState();
		restores.add(() -> project.restoreDirtyState(state));
	}
}
