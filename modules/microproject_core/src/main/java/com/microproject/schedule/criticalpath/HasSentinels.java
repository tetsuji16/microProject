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
package com.microproject.schedule.criticalpath;

import com.microproject.model.task.Task;

/**
 * Contract for the boundary conditions the scheduling algorithm installs on a project.
 *
 * <p>A project owns start and end sentinels at the boundaries of its task graph.
 * Boundary tasks without predecessors receive a start-sentinel dependency, and tasks
 * without successors receive an end-sentinel dependency. These links carry the
 * project's constraints into the forward and backward passes. The add methods install
 * the corresponding link, and the remove methods report whether a link was present.
 *
 * <p>{@code setStartConstraint} and {@code setEndConstraint} set the dates those
 * sentinels enforce. {@code setForward} selects the pass direction: forward computes
 * early dates from the start constraint, backward computes late dates from the end
 * constraint, and {@code isForward} reports the current direction.
 *
 * <p>{@code Project} skips tasks that belong to a subproject, because a subproject
 * keeps fixed dates and does not depend on the master project's sentinels.
 */
public interface HasSentinels {
	void addEndSentinelDependency(Task task);
	boolean removeEndSentinelDependency(Task task);
	void addStartSentinelDependency(Task task);
	boolean removeStartSentinelDependency(Task task);
	void setStartConstraint(long date);
	void setEndConstraint(long date);
	void setForward(boolean forward);
	boolean isForward();
	
}
