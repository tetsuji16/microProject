/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainService.AppliedBuffer;
import com.microproject.schedule.ccpm.CriticalChainService.BufferKind;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.GraphicConfiguration;

/** Issue #453: the buffers of an applied critical chain plan in the Gantt chart. */
class GanttCcpmBufferTest {
	@Test
	void theProjectBufferIsDrawnAfterTheLastTaskAndFilledAsFarAsItIsUsed() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture(10, 0.5D);
			BufferedImage without = fixture.paint();
			fixture.gantt.setCcpmBuffersVisible(true);
			BufferedImage unused = fixture.paint();
			AppliedBuffer buffer = fixture.buffer(BufferKind.PROJECT);
			GraphicConfiguration config = GraphicConfiguration.getInstance();
			int row = fixture.gantt.getRowHeights().contentYOf(2)
				+ config.getGanttBarYOffset() + config.getGanttBarHeight() / 2;
			assertTrue(differentPixels(without, unused) > 0);
			assertFalse(filled(unused, fixture.x(buffer, 0.25D), row), "an unused buffer is an outline");

			fixture.chain.setDuration(Duration.getInstance(12, TimeUnit.DAYS));
			fixture.project.recalculate();
			buffer = fixture.buffer(BufferKind.PROJECT);
			double used = buffer.buffer().consumptionRatio();
			assertTrue(used > 0D && used < 0.5D, "used: " + used);
			BufferedImage partly = fixture.paint();
			int strip = fixture.gantt.getRowHeights().contentYOf(2) + config.getGanttBarYOffset() + config.getGanttBarHeight() - 2;
			assertTrue(filled(partly, fixture.x(buffer, 0.05D), strip), "the used part");
			assertFalse(filled(partly, fixture.x(buffer, 0.05D), row), "the bar of the late task stays in sight");
			assertFalse(filled(partly, fixture.x(buffer, 0.9D), row), "the part that is left");
		});
	}

	@Test
	void theFeedingBufferIsDrawnBeforeTheTaskItProtects() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture(10, 0.5D);
			BufferedImage without = fixture.paint();
			fixture.gantt.setCcpmBuffersVisible(true);
			AppliedBuffer buffer = fixture.buffer(BufferKind.FEEDING);
			assertEquals(fixture.merge.getStart(), buffer.end());
			int top = fixture.gantt.getRowHeights().contentYOf(2);
			GraphicConfiguration config = GraphicConfiguration.getInstance();
			int row = top + config.getGanttBarYOffset() + config.getGanttBarHeight() / 2;
			int x0 = fixture.x(buffer, 0D);
			BufferedImage with = fixture.paint();
			assertNotEquals(0, differentPixels(without.getSubimage(x0 - 2, top, 5, 20), with.getSubimage(x0 - 2, top, 5, 20)));
			assertFalse(filled(with, fixture.x(buffer, 0.5D), row), "an unused buffer is an outline");

			fixture.chain.setDuration(Duration.getInstance(12, TimeUnit.DAYS));
			fixture.project.recalculate();
			assertTrue(filled(fixture.paint(), fixture.x(fixture.buffer(BufferKind.FEEDING), 0.5D), row), "all used up");
		});
	}

	/** Both CCPM overlays are pictures: no date, dependency or undo step comes from them. */
	@Test
	void switchingTheOverlaysNeverMovesATask() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture(10, 0.5D);
			long revision = fixture.project.getMutationState().revision();
			List<Long> dates = fixture.dates();
			for (int i = 0; i < 2; i++) {
				fixture.gantt.setCcpmBuffersVisible(!fixture.gantt.isCcpmBuffersVisible());
				CriticalChainDisplayState.toggle(fixture.project);
				fixture.paint();
				assertEquals(dates, fixture.dates());
			}
			assertEquals(revision, fixture.project.getMutationState().revision());
		});
	}

	@Test
	void theChartReachesTheEndOfALongProjectBuffer() throws Exception {
		Fixture[] fixture = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			fixture[0] = new Fixture(100, 1D);
			assertTrue(fixture[0].buffer(BufferKind.PROJECT).end() > fixture[0].gantt.getCoord().getEnd(), "fixture");
			fixture[0].gantt.setCcpmBuffersVisible(true);
			fixture[0].paint();
		});
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(fixture[0].buffer(BufferKind.PROJECT).end() <= fixture[0].gantt.getCoord().getEnd());
		});
	}

	@Test
	void aProjectWithoutAPlanLooksTheSameWithTheSwitchOn() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture(10, 0.5D);
			new CriticalChainService().clear(fixture.project);
			BufferedImage off = fixture.paint();
			fixture.gantt.setCcpmBuffersVisible(true);
			assertEquals(0, differentPixels(off, fixture.paint()));
		});
	}

	private static boolean filled(BufferedImage image, int x, int y) {
		Color color = new Color(image.getRGB(x, y));
		return Math.max(color.getRed(), Math.max(color.getGreen(), color.getBlue()))
			- Math.min(color.getRed(), Math.min(color.getGreen(), color.getBlue())) > 60;
	}

	private static int differentPixels(BufferedImage first, BufferedImage second) {
		int different = 0;
		for (int y = 0; y < first.getHeight(); y++)
			for (int x = 0; x < first.getWidth(); x++)
				if (first.getRGB(x, y) != second.getRGB(x, y)) different++;
		return different;
	}

	/** A chain of two tasks and a short task that feeds into the second one. */
	private static final class Fixture {
		final Project project;
		final NormalTask chain;
		final NormalTask feeder;
		final NormalTask merge;
		final Gantt gantt;

		Fixture(int chainDays, double bufferFraction) {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			project = Project.createProject(ResourcePool.createRourcePool("gantt-buffers", undo), undo);
			project.initialize(false, false);
			chain = task("Chain", chainDays);
			feeder = task("Feeder", 2);
			merge = task("Merge", 5);
			try {
				DependencyService.getInstance().newDependency(chain, merge, DependencyType.FS, 0, null);
				DependencyService.getInstance().newDependency(feeder, merge, DependencyType.FS, 0, null);
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			project.recalculate();
			CriticalChainService service = new CriticalChainService();
			service.settings(project).setEnabled(true);
			service.settings(project).setBufferFraction(bufferFraction);
			service.apply(project, null);
			gantt = new Gantt(project, "Gantt");
			gantt.setCoord(new CoordinatesConverter(project));
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "ccpm-buffers", null);
			cache.update();
			gantt.setCache(cache);
			gantt.setAnnotationFieldId(Gantt.ANNOTATION_FIELD_HIDDEN);
		}

		private NormalTask task(String name, int days) {
			NormalTask task = project.createScriptedTask();
			task.setName(name);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			task.setDuration(Duration.getInstance(days, TimeUnit.DAYS));
			return task;
		}

		AppliedBuffer buffer(BufferKind kind) {
			return new CriticalChainService().appliedBuffers(project).stream()
				.filter(buffer -> buffer.buffer().kind() == kind).findFirst().orElseThrow();
		}

		int x(AppliedBuffer buffer, double share) {
			return (int) Math.round(gantt.getCoord().toX(buffer.start() + share * (buffer.end() - buffer.start())));
		}

		List<Long> dates() {
			return project.getTaskList().stream().flatMap(task -> java.util.stream.Stream.of(task.getStart(), task.getEnd())).toList();
		}

		BufferedImage paint() {
			gantt.setSize(1600, 200);
			BufferedImage image = new BufferedImage(1600, 200, BufferedImage.TYPE_INT_RGB);
			Graphics2D graphics = image.createGraphics();
			try {
				graphics.setClip(0, 0, 1600, 200);
				gantt.paint(graphics);
			} finally {
				graphics.dispose();
			}
			return image;
		}
	}
}
