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
import com.microproject.document.Document;
/**
 * Contract for objects that expose the document they are edited in.
 *
 * <p>{@code Task} returns the project that owns the task and {@code Project} returns
 * itself: a task's document is its project, not the file-level document wrapper.
 * Callers use the result to reach the project's object event manager, calendars, and
 * dirty state without a second lookup.
 *
 * <p>The accessor reports the current owner and must not be cached across a project
 * open or close. An object that has not been connected to a project yet may report
 * {@code null}, so callers must check before use.
 */
public interface BelongsToDocument {
	/**
	 * @return the owning document, or {@code null} while the object is not connected
	 */
	Document getDocument();
}
