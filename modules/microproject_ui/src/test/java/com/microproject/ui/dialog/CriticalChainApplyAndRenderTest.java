/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistoryService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.ui.view.views.CriticalChainBufferChartPanel;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.ui.view.views.CriticalChainGraphScene;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Reproduces the "new file -> add tasks -> apply CCPM -> open the CCPM graph"
 * flow and checks that a non-empty analysis produces visible network and buffer
 * content. The buffer assertions exercise Swing painting, not desktop input.
 */
class CriticalChainApplyAndRenderTest {
	@Test
	void emptyRetractionReasonGetsSpecificUserFeedback() {
		CriticalChainBufferHistoryService.Outcome outcome = new CriticalChainBufferHistoryService.Outcome(
			CriticalChainBufferHistoryService.Status.REJECTED, "reason-required", null);
		assertEquals(UsabilityStrings.text("ccpm.retractReasonRequired"),
			CriticalChainStatusDialogBox.retractionFailureMessage(outcome));
	}

	@Test
	void duplicateTaskIdentityWarningIsLocalized() {
		String message = ResourceLevelingDialogBox.duplicateTaskIdentityMessage();
		assertEquals(UsabilityStrings.text("ccpm.duplicateTaskId"), message);
		assertFalse(message.isBlank());
		assertFalse(message.equals(UsabilityStrings.text("ccpm.analysisFailed")));
	}

	private static Project buildProjectWithTasksAndResources() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-apply", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("CCPM Apply Project");

		Task a = project.createScriptedTask();
		a.setName("Task A");
		Task b = project.createScriptedTask();
		b.setName("Task B");
		Task c = project.createScriptedTask();
		c.setName("Task C");
		// Serial dependency A -> B -> C so a critical chain exists.
		DependencyService.getInstance().newDependency(a, b, DependencyType.FS, 0L, project);
		DependencyService.getInstance().newDependency(b, c, DependencyType.FS, 0L, project);

		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName("CCPM Resource");
		Assignment.getInstance(a, resource, 1.0, 0);
		Assignment.getInstance(b, resource, 1.0, 0);
		Assignment.getInstance(c, resource, 1.0, 0);
		return project;
	}

	@Test
	void applyingCcpmProducesANonEmptyCriticalChain() throws Exception {
		Project project = buildProjectWithTasksAndResources();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(project);
		settings.setEnabled(true);
		settings.setBufferFraction(0.5);

		CriticalChainService.Analysis applied = service.apply(project, null, settings);
		assertNotNull(applied, "apply() must return an analysis for a project with tasks");
		assertFalse(applied.criticalTaskIds().isEmpty(),
				"apply() must identify a non-empty critical chain so the graph is not blank");
		assertFalse(applied.graphEdges().isEmpty(), "the critical chain graph must contain edges");

		// The replayed analysis() must return the same cached, non-empty result.
		CriticalChainService.Analysis replayed = service.analysis(project);
		assertNotNull(replayed);
		assertFalse(replayed.criticalTaskIds().isEmpty());
	}

	@Test
	void graphPanelUsesThemeTokensForDarkAndPreservesLightPalette() throws Exception {
		MicroProjectThemeTokens originalTokens = MicroProjectTheme.tokens();
		boolean wasDark = !originalTokens.appBackground().equals(MicroProjectThemeTokens.light().appBackground());
		try {
			Project project = buildProjectWithTasksAndResources();
			CriticalChainService service = new CriticalChainService();
			CriticalChainService.Settings settings = service.settings(project);
			settings.setEnabled(true);
			CriticalChainService.Analysis applied = service.apply(project, null, settings);
			CriticalChainGraphPanel panel = new CriticalChainGraphPanel(project);
			panel.setAnalysis(applied);
			panel.setSize(700, 420);

			MicroProjectTheme.installDark();
			MicroProjectThemeTokens dark = MicroProjectTheme.tokens();
			BufferedImage darkImage = paint(panel);
			assertEquals(dark.tableBackground().getRGB(), darkImage.getRGB(0, 0), "dark canvas must use the table background token");
			CriticalChainGraphScene.Node darkTask = CriticalChainGraphScene.from(project, applied).nodes().stream()
				.filter(node -> node.kind() == CriticalChainGraphScene.NodeKind.TASK).findFirst().orElseThrow();
			int taskFillX = darkTask.bounds().x() + darkTask.bounds().width() / 2;
			int taskFillY = darkTask.bounds().y() + darkTask.bounds().height() / 2;
			assertEquals(dark.headerBackground().getRGB(), darkImage.getRGB(taskFillX, taskFillY),
				"dark task nodes must use the header background token");
			assertTrue(containsColor(darkImage, dark.labelForeground()), "dark graph text must use the readable label foreground token");

			MicroProjectTheme.installLight();
			BufferedImage lightImage = paint(panel);
			assertEquals(java.awt.Color.WHITE.getRGB(), lightImage.getRGB(0, 0), "light canvas must remain white");
			assertEquals(new java.awt.Color(255, 238, 190).getRGB(), lightImage.getRGB(taskFillX, taskFillY),
				"light task nodes must retain their existing palette");
		} finally {
			if (wasDark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
		}
	}

	/** Issue #3259: the boxes of the critical chain diagram need an outline that is seen on both sides of it. */
	@Test
	void graphNodeOutlinesAreVisibleInTheDarkTheme() throws Exception {
		boolean wasDark = !MicroProjectTheme.tokens().appBackground().equals(MicroProjectThemeTokens.light().appBackground());
		try {
			Project project = buildProjectWithTasksAndResources();
			CriticalChainService service = new CriticalChainService();
			CriticalChainService.Settings settings = service.settings(project);
			settings.setEnabled(true);
			CriticalChainService.Analysis applied = service.apply(project, null, settings);
			CriticalChainGraphPanel panel = new CriticalChainGraphPanel(project);
			panel.setAnalysis(applied);
			panel.setSize(panel.getPreferredSize());
			MicroProjectTheme.installDark();
			BufferedImage image = paint(panel);
			for (CriticalChainGraphScene.Node node : CriticalChainGraphScene.from(project, applied).nodes()) {
				int x = node.bounds().x() + node.bounds().width() / 2;
				java.awt.Color outline = new java.awt.Color(image.getRGB(x, node.bounds().y()));
				for (int offset : new int[] { -3, 3 }) {
					java.awt.Color beside = new java.awt.Color(image.getRGB(x, node.bounds().y() + offset));
					double contrast = com.microproject.ui.util.ColorLuminance.contrast(outline, beside);
					org.junit.jupiter.api.Assertions.assertTrue(contrast >= 3.0, node.key() + " outline " + contrast);
				}
			}
		} finally {
			if (wasDark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
		}
	}

	private static BufferedImage paint(JComponent panel) {
		BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics graphics = image.getGraphics();
		try { panel.paint(graphics); } finally { graphics.dispose(); }
		return image;
	}

	private static boolean containsColor(BufferedImage image, java.awt.Color color) {
		for (int y = 0; y < image.getHeight(); y++)
			for (int x = 0; x < image.getWidth(); x++)
				if (image.getRGB(x, y) == color.getRGB()) return true;
		return false;
	}

	@Test
	void graphSceneProvidesStableItemsForFutureNavigationAndFiltering() throws Exception {
		Project project = buildProjectWithTasksAndResources();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(project);
		settings.setEnabled(true);
		CriticalChainService.Analysis applied = service.apply(project, null, settings);

		CriticalChainGraphScene scene = CriticalChainGraphScene.from(project, applied);
		assertEquals(applied.criticalTaskIds().size() + applied.feedingBuffers().size()
			+ applied.resourceBuffers().size() + 1, scene.nodes().size());
		CriticalChainGraphScene.Node firstTask = scene.nodes().stream()
			.filter(node -> node.kind() == CriticalChainGraphScene.NodeKind.TASK).findFirst().orElseThrow();
		assertNotNull(scene.node(firstTask.key()));
		assertEquals(firstTask, scene.nodeAt(firstTask.bounds().x(), firstTask.bounds().y()));
		assertFalse(scene.edges().isEmpty(), "the scene must retain graph relationships for the renderer and later interactions");
	}

	@Test
	void networkPanelExposesReadOnlySelectionTooltipAndStableEdgeLegend() throws Exception {
		Project project = buildProjectWithTasksAndResources();
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(project);
		settings.setEnabled(true);
		CriticalChainService.Analysis applied = service.apply(project, null, settings);
		CriticalChainGraphPanel panel = new CriticalChainGraphPanel(project);
		panel.setAnalysis(applied);
		CriticalChainGraphScene.Node task = CriticalChainGraphScene.from(project, applied).nodes().stream()
			.filter(node -> node.kind() == CriticalChainGraphScene.NodeKind.TASK).findFirst().orElseThrow();
		int x = task.bounds().x() + 5;
		int y = task.bounds().y() + 5;
		panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, x, y, 1, false));
		assertEquals(task.key(), panel.getSelectedNodeKey());
		assertNotNull(panel.getToolTipText(new MouseEvent(panel, MouseEvent.MOUSE_MOVED,
			System.currentTimeMillis(), 0, x, y, 0, false)));
		assertEquals(3, panel.legendEntries().size());
		assertFalse(project.isReadOnly(), "fixture must be writable so the graph's read-only surface is meaningful");
	}

	@Test
	void bufferChartDrawsAxesAndRecordedObservationsAtTheirPercentages() throws Exception {
		Project project = buildProjectWithTasksAndResources();
		try {
			CriticalChainService service = new CriticalChainService();
			CriticalChainService.Settings settings = service.settings(project);
			settings.setEnabled(true);
			settings.setBufferFraction(0.5);
			CriticalChainService.Analysis applied = service.apply(project, null, settings);
			SwingUtilities.invokeAndWait(() -> {
				CriticalChainBufferChartPanel chart = new CriticalChainBufferChartPanel(project);
				chart.setSize(620, 420);
				chart.showRecordedHistory();
				BufferedImage empty = paint(chart);
				// Fixed-size plot: left/top (64, 30), right/bottom (594, 368).
				// Sample between tick marks; require a distinct stroke against both sides.
				assertAxisStroke(empty, 64, 150, 2, 0, "consumption axis");
				assertAxisStroke(empty, 335, 368, 0, 2, "progress axis");

				CriticalChainBufferHistory history = project.getOrCreateTransientDocumentState(
					CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
				history.add(new CriticalChainBufferHistory.Point(new UUID(0, 1),
					Instant.parse("2026-03-01T00:00:00Z"), "a", "A", 40, 20, "GREEN", "b"));
				history.add(new CriticalChainBufferHistory.Point(new UUID(0, 2),
					Instant.parse("2026-03-02T00:00:00Z"), "a", "A", 75, 45, "GREEN", "b"));
				chart.showRecordedHistory();
				BufferedImage recorded = paint(chart);
				// Compare to the same canvas with no history. These marker samples are
				// four pixels above each expected center, off the connecting line.
				assertTrue(changedPixels(empty, recorded, 276, 296, 1) > 0, "missing 40% / 20% marker");
				assertTrue(changedPixels(empty, recorded, 462, 212, 1) > 0, "missing 75% / 45% marker");
				assertTrue(changedPixels(empty, recorded, 369, 258, 1) > 0, "missing line between observations");
				assertEquals(0, changedPixels(empty, recorded, 65, 365, 2), "history-only view adds an origin point");

				// Setting an analysis is a separate entry point: a new, unstarted
				// fixture has a real current point at 0% progress / 0% consumption.
				chart.setAnalysis(applied, true);
				assertTrue(changedPixels(recorded, paint(chart), 65, 365, 2) > 0,
					"applied analysis does not draw its current point");
			});
		} finally {
			project.dispose();
		}
	}

	private static void assertAxisStroke(BufferedImage image, int x, int y, int dx, int dy, String axis) {
		int stroke = image.getRGB(x, y);
		assertTrue(colorDistance(stroke, image.getRGB(x - dx, y - dy)) >= 90
			&& colorDistance(stroke, image.getRGB(x + dx, y + dy)) >= 90, axis + " is not visible");
	}

	private static int colorDistance(int a, int b) {
		int red = Math.abs((a >>> 16 & 255) - (b >>> 16 & 255));
		int green = Math.abs((a >>> 8 & 255) - (b >>> 8 & 255));
		int blue = Math.abs((a & 255) - (b & 255));
		return Math.max(red, Math.max(green, blue));
	}

	private static int changedPixels(BufferedImage before, BufferedImage after, int x, int y, int radius) {
		int result = 0;
		for (int row = y - radius; row <= y + radius; row++) {
			for (int column = x - radius; column <= x + radius; column++) {
				if (before.getRGB(column, row) != after.getRGB(column, row)) result++;
			}
		}
		return result;
	}

	@Test
	void bufferChartSelectsLatestOverlappingObservationByStableId() throws Exception {
		Project project = buildProjectWithTasksAndResources();
		CriticalChainBufferHistory history = project.getOrCreateTransientDocumentState(
			CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
		UUID older = UUID.randomUUID();
		UUID newer = UUID.randomUUID();
		Instant base = Instant.parse("2026-01-01T00:00:00Z");
		history.add(new CriticalChainBufferHistory.Point(older, base, "a", "A", 40, 20, "GREEN", "b"));
		history.add(new CriticalChainBufferHistory.Point(newer, base.plusSeconds(60), "a", "A", 40.05, 20.05, "GREEN", "b"));
		CriticalChainBufferChartPanel panel = new CriticalChainBufferChartPanel(project);
		panel.setSize(620, 420);
		AtomicReference<UUID> selected = new AtomicReference<>();
		panel.setSelectionListener(selected::set);
		panel.selectAt(64 + Math.round(530 * 0.40f), 30 + 338 - Math.round(338 * 0.20f));
		assertEquals(newer, selected.get());
		assertEquals(newer, panel.selectedPoint().observationId());
	}
}
