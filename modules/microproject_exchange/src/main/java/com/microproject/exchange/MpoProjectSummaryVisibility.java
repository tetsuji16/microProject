/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.util.EnumMap;

import com.microproject.model.format.ProjectSummaryVisibility;
import com.microproject.model.task.Project;

/** Optional, native-only per-view Project Summary Task visibility. */
final class MpoProjectSummaryVisibility {
	static final String ENTRY = "microproject/project-summary-visibility.json";

	private MpoProjectSummaryVisibility() { }

	static byte[] write(Project project) throws IOException {
		var values = ProjectSummaryVisibility.snapshot(project);
		if (values.isEmpty()) return null;
		var root = MpoFileImporter.JSON.createObjectNode();
		for (var view : ProjectSummaryVisibility.View.values()) {
			if (values.containsKey(view)) root.put(view.name(), values.get(view).booleanValue());
		}
		return MpoFileImporter.jsonBytes(root);
	}

	static void restore(Project project, byte[] bytes) throws IOException {
		var values = new EnumMap<ProjectSummaryVisibility.View, Boolean>(ProjectSummaryVisibility.View.class);
		if (bytes != null) {
			var root = MpoFileImporter.readTree(bytes);
			for (var view : ProjectSummaryVisibility.View.values()) {
				var value = root.path(view.name());
				if (value.isBoolean()) values.put(view, value.asBoolean());
			}
		}
		ProjectSummaryVisibility.restore(project, values);
	}

	static boolean matches(Project project, byte[] bytes) throws IOException {
		return java.util.Arrays.equals(write(project), bytes);
	}
}
