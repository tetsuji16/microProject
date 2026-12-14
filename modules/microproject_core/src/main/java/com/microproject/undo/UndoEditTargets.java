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

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.swing.undo.UndoableEdit;

import com.microproject.model.task.Task;
import com.microproject.node.Node;

/**
 * The tasks that one history step writes, so that Undo and Redo can take the same shared-edit
 * locks as the edit itself (#2450). A step that does not name its tasks is reported as unknown.
 */
public final class UndoEditTargets {
	/** A history step that names the tasks it writes. */
	public interface Targeted {
		/** The tasks, or nodes of tasks, this step writes; null when it cannot tell. */
		Collection<?> editTargets();
	}

	private UndoEditTargets() { }

	/** The tasks the step writes; empty when it writes no task; null when the step does not say. */
	public static Set<Task> tasksOf(UndoableEdit edit) {
		if (edit == null)
			return Collections.emptySet();
		if (!(edit instanceof Targeted targeted))
			return null;
		Collection<?> targets = targeted.editTargets();
		if (targets == null)
			return null;
		Set<Task> tasks = new LinkedHashSet<>();
		for (Object target : targets) {
			Object value = target instanceof Node node ? node.getImpl() : target;
			if (value instanceof Task task)
				tasks.add(task);
		}
		return tasks;
	}

	/** Targets of a compound step: known only when every child step is known. */
	static Collection<?> union(List<UndoableEdit> children) {
		Set<Object> all = new LinkedHashSet<>();
		for (UndoableEdit child : children) {
			Set<Task> tasks = tasksOf(child);
			if (tasks == null)
				return null;
			all.addAll(tasks);
		}
		return all;
	}

	/** One target, or the members of a multiple selection. */
	static Collection<?> of(Object target) {
		if (target == null)
			return Collections.emptySet();
		if (target instanceof Collection<?> collection)
			return collection;
		return List.of(target);
	}
}
