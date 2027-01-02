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

import java.util.Collection;

import com.microproject.node.Node;

public interface SubprojectHandler {
	void switchToResourcesOfProject(Project useMe);
	Collection<Object> getReferringSubprojectTasks();
	void setReferringSubprojectTasks(Collection<?> referringSubprojectTasks);
	Task getContainingSubprojectTask();
	void setContainingSubprojectTask(Task containingSubprojectTask);
	long getReferringSubprojectTaskDependencyDate();
	String getSubprojectOf();
	void addSubproject(Project subproject, Node subprojectNode, boolean creating, boolean currentlyOpen);
	/**
	 * Replaces the loaded child behind an existing master placeholder.  The
	 * placeholder itself is deliberately retained so its persisted path,
	 * read-only setting and any master-level dependencies continue to refer to
	 * the same linked project.
	 */
	void replaceSubproject(Project previous, Project replacement, Node subprojectNode);
	/** Takes back {@link #addSubproject} for a child that is not opened after all. The placeholder stays. */
	void removeSubproject(Project subproject, Node subprojectNode);
	SubProj createSubProj(long subprojectUniqueId);
	boolean canInsertProject(long projectId);
	/** True when attaching the candidate below this master would close a reference cycle. */
	default boolean wouldCreateCircularReference(Project candidate) {
		return false;
	}
	/** A user-visible master → child → … → master path when a circular insertion is rejected. */
	default String describeCircularReference(Project candidate) {
		return "";
	}
	boolean hasSubprojectReference(String fileName);
}
