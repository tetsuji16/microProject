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
package com.microproject.ui.dialog;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/**
 * The item formats of one document's Timeline. They belong to the document and not to the view, because the
 * view can be rebuilt over the same document while its Undo history stays. They are saved with the workspace.
 */
final class TimelineItemFormats {
	private static final Pattern KEY = Pattern.compile("item\\.(-?\\d{1,18})\\..+");
	private final Project project;
	private final Map<Long, TimelineItemFormat> formats = new LinkedHashMap<>();
	private boolean loaded;
	private Runnable view = () -> { };

	/** Formats of any task; used by settings that no document owns. */
	TimelineItemFormats() { this(null); }

	private TimelineItemFormats(Project project) { this.project = project; }

	static TimelineItemFormats of(Project project) {
		return project.getOrCreateTransientDocumentState(TimelineItemFormats.class, () -> new TimelineItemFormats(project));
	}

	/** The pane that shows these formats now. */
	void showIn(Runnable refresh) { view = Objects.requireNonNull(refresh); }

	void refreshView() { view.run(); }

	/** The format of a task of this document; a task of a linked file can have the same unique ID. */
	TimelineItemFormat of(Task task) {
		if (project != null && task.getOwningProject() != project) return TimelineItemFormat.NONE;
		return formats.getOrDefault(task.getUniqueId(), TimelineItemFormat.NONE);
	}

	void set(Task task, TimelineItemFormat format) {
		loaded = true;
		if (TimelineItemFormat.NONE.equals(format)) formats.remove(task.getUniqueId());
		else formats.put(task.getUniqueId(), format);
	}

	/** A deleted task keeps its format for Undo, but a later task with its ID must not find it in the file. */
	void save(Properties p) {
		if (formats.isEmpty()) return;
		Set<Long> tasks = project == null ? formats.keySet()
			: project.getTasks().stream().map(Task::getUniqueId).collect(Collectors.toSet());
		formats.forEach((id, format) -> {
			if (tasks.contains(id)) format.save(p, "item." + id + ".");
		});
	}

	/** Loads the saved formats once; a workspace applied later is older than the document and its history. */
	void restore(Properties p) {
		if (loaded) return;
		loaded = true;
		for (String key : p.stringPropertyNames()) {
			Matcher item = KEY.matcher(key);
			if (!item.matches()) continue;
			Long id = Long.valueOf(item.group(1));
			TimelineItemFormat format = TimelineItemFormat.restore(p, "item." + id + ".");
			if (!TimelineItemFormat.NONE.equals(format)) formats.put(id, format);
		}
	}
}
