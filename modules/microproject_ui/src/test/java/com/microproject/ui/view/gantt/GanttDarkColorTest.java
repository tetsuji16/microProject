/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.MicrosoftProjectGanttPalette;
import com.microproject.view.configuration.BarFormat;

/** The fixed colours of the Gantt chart must stand out on the dark chart and stay as they are elsewhere (#2988). */
@ResourceLock("LookAndFeel")
class GanttDarkColorTest {
	private static final Map<String, Color> LIGHT = Map.of(
		"gray critical", new Color(0x111827),
		"orange critical", new Color(0x9B1C1C),
		"drawing outline", new Color(0x005A57),
		"late task", new Color(0xB4237A),
		"purple task", new Color(0x7A4FB5),
		"driven successors", new Color(0x7C3AED),
		"default critical", new Color(0xC00000),
		"critical outline of a user colour", new Color(0xC00000),
		"project start line", new Color(0xC00000));

	@Test
	void fixedColoursHaveEnoughContrastOnTheDarkChart() throws Exception {
		inTheme(true, () -> {
			Color chart = new MicrosoftProjectGanttPalette().getChartBackground();
			assertTrue(ColorLuminance.isDark(chart));
			Map<String, Color> colours = colours();
			for (GanttBarColorScheme scheme : EnumSet.complementOf(EnumSet.of(GanttBarColorScheme.DEFAULT))) {
				colours.put(scheme + " task", scheme.getTaskColor());
				colours.put(scheme + " critical", scheme.getCriticalColor());
				assertNotEquals(scheme.getTaskColor(), scheme.getCriticalColor());
			}
			List<Color> paths = new ArrayList<>();
			for (TaskPathAnalyzer.Kind kind : TaskPathAnalyzer.Kind.values()) {
				paths.add(GanttRenderer.taskPathColor(kind));
				colours.put(kind.name(), GanttRenderer.taskPathColor(kind));
			}
			assertEquals(paths.size(), new HashSet<>(paths).size(), "the task paths must be told apart");
			colours.forEach((name, colour) -> assertTrue(contrast(colour, chart) >= 3,
				name + " has contrast " + contrast(colour, chart)));
		});
	}

	@Test
	void lightScreenKeepsItsColours() throws Exception {
		inTheme(false, () -> assertEquals(LIGHT, colours()));
	}

	@Test
	void paperKeepsTheLightColoursInTheDarkTheme() throws Exception {
		inTheme(true, () -> MicroProjectTheme.onPaper(() -> assertEquals(LIGHT, colours())));
	}

	@Test
	void aColourSetByTheUserIsNotReplaced() throws Exception {
		for (boolean dark : new boolean[] { false, true })
			inTheme(dark, () -> assertEquals(new Color(0x111827), GanttRendererSupport.resolveTaskBarColor(false, true,
				0x111827, null, null, Color.GRAY, GanttBarColorScheme.GRAY.getCriticalColor())));
	}

	private static Map<String, Color> colours() {
		Map<String, Color> colours = new LinkedHashMap<>();
		colours.put("gray critical", GanttBarColorScheme.GRAY.getCriticalColor());
		colours.put("orange critical", GanttBarColorScheme.ORANGE.getCriticalColor());
		colours.put("drawing outline", Gantt.drawingOutlineColor());
		colours.put("late task", GanttRenderer.lateTaskColor());
		colours.put("purple task", GanttBarColorScheme.PURPLE.getTaskColor());
		colours.put("driven successors", GanttRenderer.taskPathColor(TaskPathAnalyzer.Kind.DRIVEN_SUCCESSORS));
		var palette = new MicrosoftProjectGanttPalette();
		var critical = new BarFormat();
		critical.setId("Bar.critical");
		colours.put("default critical", palette.getCriticalTaskColor());
		colours.put("critical outline of a user colour", palette.getAccentColor(critical, null, null));
		colours.put("project start line", palette.getProjectLineColor());
		return colours;
	}

	private static double contrast(Color a, Color b) {
		double first = ColorLuminance.relativeLuminance(a), second = ColorLuminance.relativeLuminance(b);
		return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
	}

	private static void inTheme(boolean dark, Runnable body) throws Exception {
		var originalLookAndFeel = UIManager.getLookAndFeel();
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try {
			SwingUtilities.invokeAndWait(() -> {
				FlatLafSupport.reapplyLookAndFeel(dark);
				body.run();
			});
		} finally {
			FlatLafSupport.reapplyLookAndFeel(originalDark);
			UIManager.setLookAndFeel(originalLookAndFeel);
		}
	}
}
