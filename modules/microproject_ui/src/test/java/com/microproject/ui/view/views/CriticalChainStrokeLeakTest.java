/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatUiSupport;

/** Issue #3283: the line style of one part of a CCPM diagram must not carry over to the next part. */
class CriticalChainStrokeLeakTest {
	private static final List<Long> TASKS = List.of(1L, 2L, 3L);

	private boolean originalDark;

	@BeforeEach
	void captureTheme() {
		originalDark = FlatUiSupport.isDarkTheme();
	}

	@AfterEach
	void restoreTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> install(originalDark));
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void nodeOutlinesStaySolidAfterTheDashedBufferLinks(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			install(dark);
			CriticalChainGraphPanel panel = graph();
			BufferedImage image = paint(panel);
			for (CriticalChainGraphScene.Node node : scene().nodes()) {
				CriticalChainGraphScene.Bounds box = node.bounds();
				int outline = image.getRGB(box.x() + 12, box.y());
				assertNotEquals(image.getRGB(box.x() + 12, box.y() + 5), outline, node.key() + " has an outline");
				for (int x = box.x() + 12; x < box.x() + box.width() - 12; x++)
					assertEquals(outline, image.getRGB(x, box.y()), node.key() + " outline breaks at x=" + x);
			}
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void selectingABoxHighlightsOnlyItsDirectNeighborsAndRestoresOriginalPixels(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			install(dark);
			CriticalChainGraphPanel panel = graph();
			BufferedImage before = paint(panel);
			CriticalChainGraphScene.Node first = scene().nodes().get(0);
			panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_CLICKED, 0L, InputEvent.BUTTON1_DOWN_MASK,
					first.bounds().x() + 20, first.bounds().y() + 20, 1, false, MouseEvent.BUTTON1));
			assertEquals(first.key(), panel.getSelectedNodeKey());
			BufferedImage after = paint(panel);
			for (CriticalChainGraphScene.Node node : scene().nodes()) {
				if (node.key().equals(first.key()) || node.key().equals("task:2")) {
					assertFalse(java.util.Arrays.equals(pixels(before, node.bounds()), pixels(after, node.bounds())), node.key());
					var b = node.bounds();
					assertArrayEquals(before.getRGB(b.x()+6,b.y()+6,b.width()-12,b.height()-12,null,0,b.width()-12),
						after.getRGB(b.x()+6,b.y()+6,b.width()-12,b.height()-12,null,0,b.width()-12), "outline only");
				} else assertArrayEquals(pixels(before, node.bounds()), pixels(after, node.bounds()), node.key());
			}
			panel.selectKey(null);
			BufferedImage restored = paint(panel);
			for (var node : scene().nodes())
				assertArrayEquals(pixels(before, node.bounds()), pixels(restored, node.bounds()), node.key());
		});
	}

	/** The same two rows of tasks, with or without a buffer protecting the far-left task. */
	private static CriticalChainService.Analysis feederAnalysis(boolean withFeeder) {
		var buffer = analysis().projectBuffer();
		var dependency = CriticalChainService.ChainEdge.Kind.DEPENDENCY;
		var resource = CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT;
		return new CriticalChainService.Analysis(null, List.of(1L, 2L, 3L, 4L, 5L, 6L), 1000L,
				Map.of(), buffer, withFeeder ? Map.of(1L, buffer) : Map.of(), Map.of(),
				List.of(new CriticalChainService.ChainEdge(1L, 2L, dependency),
						new CriticalChainService.ChainEdge(2L, 3L, resource),
						new CriticalChainService.ChainEdge(4L, 5L, dependency),
						new CriticalChainService.ChainEdge(5L, 6L, resource)));
	}

	private static BufferedImage paintedFeeder(boolean withFeeder) {
		CriticalChainGraphPanel panel = new CriticalChainGraphPanel(null);
		panel.setAnalysis(feederAnalysis(withFeeder));
		panel.setSize(panel.getPreferredSize());
		return paint(panel);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void feedingArrowHasAVisibleHeadOutsideTheProtectedTask(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			install(dark);
			BufferedImage before = paintedFeeder(false);
			BufferedImage after = paintedFeeder(true);
			var target = CriticalChainGraphScene.from(null, feederAnalysis(true)).node("task:1").bounds();
			int right = target.x() + target.width();
			// A head pointing left widens away from its tip; a thin/dashed shaft cannot satisfy both samples.
			int near = 0, far = 0;
			for (int y = target.y() + 4; y < target.y() + target.height() - 4; y++) {
				if (before.getRGB(right + 2, y) != after.getRGB(right + 2, y)) near++;
				if (before.getRGB(right + 6, y) != after.getRGB(right + 6, y)) far++;
			}
			assertTrue(near > 0 && far >= 5 && far > near, "visible feeding arrow width near/far: " + near + "/" + far);
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void feedingLinkStaysClearOfUnrelatedBoxesAndTheirApproaches(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			install(dark);
			BufferedImage before = paintedFeeder(false);
			BufferedImage after = paintedFeeder(true);
			// Include the collar around each box: edges drawn behind a filled node still alter its approach.
			for (var node : CriticalChainGraphScene.from(null, feederAnalysis(false)).nodes()) {
				if (!node.key().equals("task:1"))
					assertArrayEquals(pixels(before, node.bounds()), pixels(after, node.bounds()), node.key());
			}
		});
	}

	/** Two other buffers force the last two routes to span the same rows of the first column gutter. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void eachOfTwoProtectionsInTheSameColumnKeepsItsOwnLine(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			install(dark);
			var b = analysis().projectBuffer();
			var feeders = Map.of(1L, b, 2L, b, 3L, b, 4L, b);
			// Use the map's actual iteration order so this fixture does not depend on the JVM's map seed.
			var ids = List.copyOf(feeders.keySet());
			var edges = List.of(new CriticalChainService.ChainEdge(ids.get(2), ids.get(0),
							CriticalChainService.ChainEdge.Kind.DEPENDENCY),
					new CriticalChainService.ChainEdge(ids.get(0), ids.get(1),
							CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT));
			var analysis = new CriticalChainService.Analysis(null, ids, 1000L, Map.of(), b, feeders, Map.of(), edges);
			var panel = new CriticalChainGraphPanel(null);
			panel.setAnalysis(analysis);
			panel.setSize(panel.getPreferredSize());
			var image = paint(panel);
			var scene = CriticalChainGraphScene.from(null, analysis);
			var lower = scene.node("task:" + ids.get(3)).bounds();
			var next = scene.node("task:" + ids.get(0)).bounds();
			int background = image.getRGB(0, 0);
			int separatedRows = 0;
			for (int y = lower.y() + lower.height() + 4; y < lower.y() + lower.height() + 32; y++) {
				int first = -1;
				for (int x = lower.x() + lower.width() + 3; x < next.x() - 3; x++) {
					if (image.getRGB(x, y) == background) continue;
					if (first < 0) first = x;
					else if (x - first >= 5) {
						separatedRows++;
						break;
					}
				}
			}
			assertTrue(separatedRows >= 3, "two buffer routes must remain distinguishable in the gutter");
		});
	}

	/** The buffer chart draws its history with a thick line before the legend. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void theLegendKeyKeepsItsThinOutline(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			install(dark);
			CriticalChainBufferChartPanel panel = new CriticalChainBufferChartPanel(null);
			panel.setSize(620, 420);
			panel.setAnalysis(analysis(), true);
			BufferedImage image = paint(panel);
			// The first legend key: 196 pixels left of the plot's right edge, one row below its top.
			int x = 64 + (panel.getWidth() - 64 - 26) - 196;
			int y = 30 + 16 - 10;
			assertEquals(CriticalChainBufferChartPanel.zoneColor(CriticalChainBufferChartPanel.Zone.GREEN).getRGB(),
					image.getRGB(x + 1, y + 6), "the outline must not cover the second pixel of the key");
		});
	}

	private static void install(boolean dark) {
		if (dark) MicroProjectTheme.installDark();
		else MicroProjectTheme.installLight();
	}

	private static CriticalChainService.Analysis analysis() {
		CriticalChainService.Buffer buffer = new CriticalChainService.Buffer(1000L, 250L, 750L, 0.25D,
				CriticalChainService.BufferStatus.GREEN, CriticalChainService.BufferKind.PROJECT);
		return new CriticalChainService.Analysis(null, TASKS, 1000L, Map.of(), buffer, Map.of(3L, buffer), Map.of(),
				List.of(new CriticalChainService.ChainEdge(1L, 2L, CriticalChainService.ChainEdge.Kind.DEPENDENCY),
						new CriticalChainService.ChainEdge(2L, 3L, CriticalChainService.ChainEdge.Kind.RESOURCE_CONSTRAINT)));
	}

	private static CriticalChainGraphScene scene() {
		return CriticalChainGraphScene.from(null, analysis());
	}

	private static CriticalChainGraphPanel graph() {
		CriticalChainGraphPanel panel = new CriticalChainGraphPanel(null);
		panel.setAnalysis(analysis());
		panel.setSize(panel.getPreferredSize());
		return panel;
	}

	private static BufferedImage paint(JComponent component) {
		BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		try {
			component.paint(graphics);
		} finally {
			graphics.dispose();
		}
		return image;
	}

	private static int[] pixels(BufferedImage image, CriticalChainGraphScene.Bounds box) {
		return image.getRGB(box.x() - 3, box.y() - 3, box.width() + 6, box.height() + 6, null, 0, box.width() + 6);
	}
}
