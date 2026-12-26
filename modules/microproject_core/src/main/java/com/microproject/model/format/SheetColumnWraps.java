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
package com.microproject.model.format;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import com.microproject.model.task.Project;

/** Native-only body wrapping for the sheets that do not own a project task-column layout. */
public final class SheetColumnWraps implements com.microproject.transaction.ModelMemento.DocumentContent {
	public enum View { TASK_USAGE, RESOURCE_SHEET, RESOURCE_USAGE }

	private final Map<View, Set<String>> byView = new EnumMap<>(View.class);

	public static Set<String> get(Project project, View view) {
		SheetColumnWraps state = project.findTransientDocumentState(SheetColumnWraps.class);
		return state == null ? Set.of() : state.get(view);
	}

	public static void set(Project project, View view, Set<String> fields) {
		if (fields.isEmpty() && project.findTransientDocumentState(SheetColumnWraps.class) == null)
			return;
		project.getOrCreateTransientDocumentState(SheetColumnWraps.class, SheetColumnWraps::new).set(view, fields);
	}

	private synchronized Set<String> get(View view) {
		return byView.getOrDefault(view, Set.of());
	}

	private synchronized void set(View view, Set<String> fields) {
		if (fields.isEmpty())
			byView.remove(view);
		else
			byView.put(view, Set.copyOf(fields));
	}
}
