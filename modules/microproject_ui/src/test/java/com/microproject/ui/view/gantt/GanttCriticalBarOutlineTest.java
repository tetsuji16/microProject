/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.options.CalendarOption;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.configuration.GanttBarFormatOverrides;

/** Issue #3008: the outline of a critical bar follows the colour the view chose for it. */
class GanttCriticalBarOutlineTest {
	private static final Color RED = new Color(0xC00000);
	private static final int ROW = 24;
	/** Fewer pixels than the outline of one two-day bar, more than stray blending produces. */
	private static final int OUTLINE_PIXELS = 10;

	@Test
	void theDefaultSchemeKeepsTheRedOutline() throws Exception {
		paint(gantt -> { }, (image, gantt) -> assertOutline(image, RED));
	}

	@Test
	void eachColourSchemeDrawsItsOwnCriticalColour() throws Exception {
		for (GanttBarColorScheme scheme : GanttBarColorScheme.values()) {
			if (scheme.getCriticalColor() == null)
				continue;
			paint(gantt -> gantt.setBarColorScheme(scheme), (image, gantt) -> {
				assertOutline(image, scheme.getCriticalColor());
				if (!RED.equals(scheme.getCriticalColor()))
					assertEquals(0, count(image, RED), scheme + " must replace the default red");
			});
		}
	}

	@Test
	void taskPathAndLateTasksShowOnACriticalBar() throws Exception {
		paint(gantt -> gantt.setTaskPath(TaskPathAnalyzer.Kind.PREDECESSORS, List.of(second(gantt))),
			(image, gantt) -> assertOutline(image, GanttRenderer.taskPathColor(TaskPathAnalyzer.Kind.PREDECESSORS)));
		paint(gantt -> {
			Project project = gantt.getProject();
			project.saveCurrentToSnapshot(Snapshottable.BASELINE, true, null);
			first(gantt).setDuration(CalendarOption.getInstance().getMillisPerDay() * 4);
			project.recalculate();
			gantt.setLateTasksVisible(true);
		}, (image, gantt) -> assertOutline(image, GanttRenderer.lateTaskColor()));
	}

	@Test
	void hidingCriticalTasksDrawsTheOrdinaryColour() throws Exception {
		paint(gantt -> {
			gantt.setBarColorScheme(GanttBarColorScheme.ORANGE);
			gantt.setCriticalTasksVisible(false);
		}, (image, gantt) -> {
			assertOutline(image, GanttBarColorScheme.ORANGE.getTaskColor());
			assertEquals(0, count(image, RED));
		});
	}

	@Test
	void aBarTheUserColouredKeepsItsFillAndTheRedOutline() throws Exception {
		Color chosen = new Color(0x3366AA);
		paint(gantt -> {
			gantt.setBarColorScheme(GanttBarColorScheme.ORANGE);
			for (NormalTask task : List.of(first(gantt), second(gantt)))
				gantt.applyBarFormat(task, new GanttBarFormatOverrides.BarFormat(null, chosen.getRGB() & 0xffffff, null));
		}, (image, gantt) -> {
			assertOutline(image, RED);
			assertOutline(image, chosen);
		});
	}

	private interface Check {
		void accept(BufferedImage image, Gantt gantt);
	}

	private static NormalTask first(Gantt gantt) {
		return (NormalTask) gantt.getProject().getTasks().get(0);
	}

	private static NormalTask second(Gantt gantt) {
		return (NormalTask) gantt.getProject().getTasks().get(1);
	}

	/** Two linked tasks, both critical, painted through the view's own renderer and bar styles. */
	private static void paint(Consumer<Gantt> setup, Check check) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("critical-outline", undo), undo);
			project.initialize(false, false);
			NormalTask predecessor = project.createScriptedTask();
			NormalTask successor = project.createScriptedTask();
			predecessor.setName("Predecessor");
			successor.setName("Successor");
			predecessor.setDuration(CalendarOption.getInstance().getMillisPerDay() * 2);
			successor.setDuration(CalendarOption.getInstance().getMillisPerDay() * 2);
			try {
				com.microproject.model.dependency.DependencyService.getInstance().newDependency(predecessor, successor,
					com.microproject.model.dependency.DependencyType.FS, 0L, GanttCriticalBarOutlineTest.class);
			} catch (Exception e) {
				throw new AssertionError(e);
			}
			project.recalculate();
			assertTrue(predecessor.isCritical() && successor.isCritical(), "fixture tasks must be critical");
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "critical-outline", null);
			Gantt gantt = new Gantt(project, "Gantt");
			try {
				gantt.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "standard"));
				cache.update();
				gantt.setCache(cache);
				gantt.setRowHeight(ROW);
				gantt.setCoord(new com.microproject.ui.view.timescale.CoordinatesConverter(project));
				// The project start and current date lines are drawn in the same red as the default outline.
				gantt.setProjectStartLineVisible(false);
				gantt.setCurrentDateLineVisible(false);
				setup.accept(gantt);
				cache.update();
				BufferedImage image = new BufferedImage(800, ROW * 2, BufferedImage.TYPE_INT_RGB);
				Graphics2D graphics = image.createGraphics();
				try {
					Rectangle bounds = new Rectangle(0, 0, image.getWidth(), image.getHeight());
					graphics.setClip(bounds);
					gantt.setSize(image.getWidth(), image.getHeight());
					((GanttUI) gantt.getUI()).getGanttRenderer().paint(graphics, bounds);
				} finally {
					graphics.dispose();
				}
				check.accept(image, gantt);
			} finally {
				gantt.cleanUp();
				cache.close();
				reference.close();
			}
		});
	}

	private static void assertOutline(BufferedImage image, Color colour) {
		assertFalse(count(image, colour) < OUTLINE_PIXELS, () -> String.format("#%06X is drawn on %d pixels",
			colour.getRGB() & 0xffffff, count(image, colour)));
	}

	private static int count(BufferedImage image, Color colour) {
		int found = 0;
		for (int y = 0; y < image.getHeight(); y++)
			for (int x = 0; x < image.getWidth(); x++)
				if ((image.getRGB(x, y) & 0xffffff) == (colour.getRGB() & 0xffffff))
					found++;
		return found;
	}
}
