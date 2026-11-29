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
import com.microproject.model.dependency.HasDependencies;

/**
 * Identity-only view of a task at one end of a dependency.
 *
 * <p>A reference carries the task's persisted {@code uniqueId} together with its
 * {@link Project}, which is what identifies the task across save and reload. Node and
 * view models keep references so a dependency can be resolved or rendered without
 * holding a task instance.
 *
 * <p>Implementations such as {@code TaskLinkReferenceImpl} are deliberately not
 * schedulable: they report no calendar, expose empty dependency lists, and
 * {@code dependsOn} is always {@code false}. Resolve the real task through the project
 * before reading dates, durations, or calendars, and do not grow the reference into a
 * partial task.
 */
public interface TaskLinkReference extends HasDependencies,HasProject{
	/**
	 * @return the referenced task's persisted unique id, unique within its project
	 */
	public long getUniqueId();

}
