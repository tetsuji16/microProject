/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.spreadsheet.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;

import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.undo.DataFactoryUndoController;

class SimpleRendererDiagnosticTest {
	@Test
	void warningUnderlineAppliesOnlyToStartFinishAndDurationOfAffectedTasks() throws Exception {
		GlobalPreferences preferences = new GlobalPreferences();
		boolean originalWarnings = preferences.isShowTaskWarnings();
		boolean originalSuggestions = preferences.isShowTaskSuggestions();
		try {
			preferences.setShowTaskWarnings(true);
			preferences.setShowTaskSuggestions(false);
			NormalTask successor = conflictingSuccessor();

			assertEquals(SimpleRenderer.Diagnostic.WARNING, SimpleRenderer.diagnosticFor(successor, "Field.start"));
			assertEquals(SimpleRenderer.Diagnostic.WARNING, SimpleRenderer.diagnosticFor(successor, "Field.finish"));
			assertEquals(SimpleRenderer.Diagnostic.WARNING, SimpleRenderer.diagnosticFor(successor, "Field.duration"));
			assertEquals(SimpleRenderer.Diagnostic.NONE, SimpleRenderer.diagnosticFor(successor, "Field.name"));
			assertEquals(SimpleRenderer.Diagnostic.NONE, SimpleRenderer.diagnosticFor(successor, null));
			assertEquals(SimpleRenderer.Diagnostic.NONE, SimpleRenderer.diagnosticFor("not a task", "Field.start"));

			preferences.setShowTaskWarnings(false);
			assertEquals(SimpleRenderer.Diagnostic.NONE, SimpleRenderer.diagnosticFor(successor, "Field.start"));

			preferences.setShowTaskWarnings(true);
			successor.setIgnoreWarnings(true);
			assertEquals(SimpleRenderer.Diagnostic.NONE, SimpleRenderer.diagnosticFor(successor, "Field.start"));
			assertEquals(SimpleRenderer.Diagnostic.WARNING, SimpleRenderer.diagnosticFor(successor, "Field.start", true));
			assertTrue(successor.isIgnoreWarnings(), "display does not change stored ignore status");
		} finally {
			preferences.setShowTaskWarnings(originalWarnings);
			preferences.setShowTaskSuggestions(originalSuggestions);
		}
	}

	@Test
	void sharedRendererResetsTheFlagForCellsWithoutDiagnostics() {
		SimpleRenderer renderer = new SimpleRenderer();
		renderer.getTableCellRendererComponent(null, "value", false, false, -1, -1);
		assertEquals(SimpleRenderer.Diagnostic.NONE, renderer.getDiagnostic());
	}

	@Test
	void underlineColorsStayVisibleOnTheThemeCellBackground() {
		boolean wasDark = FlatUiSupport.isDarkTheme();
		try {
			MicroProjectTheme.installLight();
			assertEquals(new Color(0xD13438), SimpleRenderer.diagnosticColor(SimpleRenderer.Diagnostic.WARNING));
			assertEquals(new Color(0x107C10), SimpleRenderer.diagnosticColor(SimpleRenderer.Diagnostic.SUGGESTION));

			MicroProjectTheme.installDark();
			for (SimpleRenderer.Diagnostic diagnostic : new SimpleRenderer.Diagnostic[] {
					SimpleRenderer.Diagnostic.WARNING, SimpleRenderer.Diagnostic.SUGGESTION }) {
				double ratio = contrast(SimpleRenderer.diagnosticColor(diagnostic), FlatUiSupport.tableBackground());
				assertTrue(ratio >= 3.0, diagnostic + " underline contrast on the dark cell background was " + ratio);
			}
		} finally {
			if (wasDark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
		}
	}

	private static double contrast(Color a, Color b) {
		double la = luminance(a);
		double lb = luminance(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	private static double luminance(Color c) {
		double[] v = { c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0 };
		for (int i = 0; i < 3; i++)
			v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
		return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
	}

	private static NormalTask conflictingSuccessor() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("renderer-diagnostic", undo), undo);
		project.initialize(false, false);
		NormalTask predecessor = new NormalTask(project);
		predecessor.setName("Predecessor");
		project.connectTask(predecessor);
		project.getSchedulingAlgorithm().addObject(predecessor);
		predecessor.getCurrentSchedule().setStart(project.getStart());
		predecessor.setDuration(2L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		NormalTask successor = new NormalTask(project);
		successor.setName("Successor");
		project.connectTask(successor);
		project.getSchedulingAlgorithm().addObject(successor);
		successor.getCurrentSchedule().setStart(project.getStart());
		successor.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, new Object());
		successor.setManualDates(predecessor.getStart(), predecessor.getEnd());
		return successor;
	}
}
