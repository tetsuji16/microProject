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
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;

import com.microproject.model.dependency.DependencyService;
import com.microproject.util.FilePathUtils;

public class ExternalTaskManager {
	private final List<Task> externalTasks = new ArrayList<>();
	private Resolutions resolutions;
	
	public void add(Task task) {
		externalTasks.add(task);
	}
	
	/**
	 * Resolves external-task placeholders against a project that is already open. It never opens a
	 * file itself: an external project path from a file is only compared with open projects' file
	 * names, so it cannot open a project automatically (reviewed for #1879).
	 */
	public void handleExternalTasks(Project project, boolean opening, boolean saving) {
		Iterator<Task> i = externalTasks.iterator();
		Portfolio portfolio = ProjectFactory.getInstance().getPortfolio();
		while (i.hasNext()) {
			Task externalTask = i.next();
			
			if (externalTask.getProjectId() == project.getUniqueId()
					|| FilePathUtils.sameFileIdentity(externalTask.getExternalProjectFile(), project.getFileName())) {
				Task realTask = project.findByUniqueId(externalTask.getUniqueId());
				if (realTask == null) {
					// The external task can refer to a task UID that was removed or
					// remapped in the target project. Keep the unresolved placeholder;
					// never dereference null during a project-open broadcast.
					continue;
				}
				int index = externalTasks.indexOf(externalTask);
				Runnable rollback = treatOpenedTask(externalTask,realTask,opening);
				if (opening) {
					if (resolutions != null)
						resolutions.made.add(new Resolution(this, externalTask, index, rollback));
					i.remove();
				}
			}
		}
	}

	/** Captures close-relevant task references without resolving file identities. */
	void collectCloseInputs(Project owner, Project target, List<CloseInput> inputs,
			Map<Project, Map<Long, Task>> taskIndex) {
		if (externalTasks.isEmpty()) return;
		Map<Long, Task> targetTasks = taskIndex.computeIfAbsent(target, project -> {
			Map<Long, Task> index = new HashMap<>();
			for (var tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
				Task task = tasks.next();
				index.putIfAbsent(task.getUniqueId(), task);
			}
			return index;
		});
		for (Task placeholder : externalTasks) {
			Task real = targetTasks.get(placeholder.getUniqueId());
			if (real != null) inputs.add(new CloseInput(owner, placeholder, target, real,
				placeholder.getProjectId(), placeholder.getExternalProjectFile(), target.getUniqueId(), target.getFileName()));
		}
	}

	record CloseInput(Project owner, Task placeholder, Project target, Task real, long linkProjectId, String linkPath,
			long targetId, String targetPath) {
		/** Call off the EDT and outside the product coordinator; aliases may need filesystem I/O. */
		boolean matches() {
			return linkProjectId == targetId || FilePathUtils.sameFileIdentity(linkPath, targetPath);
		}
		boolean sameInput(CloseInput other) {
			return owner == other.owner && placeholder == other.placeholder && target == other.target && real == other.real
				&& linkProjectId == other.linkProjectId && targetId == other.targetId
				&& Objects.equals(linkPath, other.linkPath) && Objects.equals(targetPath, other.targetPath);
		}
		void apply() {
			// This is the close-only branch of treatOpenedTask: no event or I/O.
			placeholder.setExternal(true);
		}
	}

	private Runnable treatOpenedTask(Task externalTask, Task realTask, boolean opening) {
		if (opening) {
			Runnable rollback = DependencyService.getInstance().resolveExternalTaskAndRemovePlaceholder(externalTask, realTask, this);
			externalTask.setExternal(false);
			realTask.invalidateSchedules();
			realTask.markAllDependentTasksAsNeedingRecalculation(true);
			return rollback;
		} else {
			externalTask.setExternal(true);
			return () -> externalTask.setExternal(false);
		}
	}

	private record Resolution(ExternalTaskManager owner, Task placeholder, int index, Runnable rollback) {
		void takeBack() {
			try {
				rollback.run();
			} finally {
				placeholder.setExternal(true);
				owner.externalTasks.add(Math.min(index, owner.externalTasks.size()), placeholder);
			}
		}
	}

	/**
	 * Remembers which external links are resolved in several projects until it is closed. Two projects can link
	 * to one task, and each resolution restores the whole link list of that task, so only the exact reverse
	 * order over all projects takes them back.
	 */
	static final class Resolutions implements AutoCloseable {
		private final List<Project> projects;
		private final List<Resolution> made = new ArrayList<>();

		Resolutions(List<Project> projects) {
			this.projects = List.copyOf(projects);
			for (Project project : this.projects) project.getExternalTaskManager().resolutions = this;
		}

		List<Project> changedProjects() {
			return projects.stream().filter(project -> made.stream()
				.anyMatch(resolution -> resolution.owner() == project.getExternalTaskManager())).toList();
		}

		void rollback() {
			Throwable failure = null;
			while (!made.isEmpty()) {
				try { made.removeLast().takeBack(); }
				catch (RuntimeException | Error current) {
					if (failure == null) failure = current; else failure.addSuppressed(current);
				}
			}
			if (failure instanceof Error error) throw error;
			if (failure instanceof RuntimeException runtime) throw runtime;
		}

		@Override public void close() {
			for (Project project : projects) project.getExternalTaskManager().resolutions = null;
		}
	}

	int retainedResolutionCount() { return resolutions == null ? 0 : resolutions.made.size(); }

}
