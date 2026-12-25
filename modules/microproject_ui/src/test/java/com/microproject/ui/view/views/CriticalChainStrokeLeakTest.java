/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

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
	void selectingABoxLeavesTheOtherBoxesAsTheyWere(boolean dark) throws Exception {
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
				if (node.key().equals(first.key())) continue;
				assertArrayEquals(pixels(before, node.bounds()), pixels(after, node.bounds()), node.key());
			}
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
