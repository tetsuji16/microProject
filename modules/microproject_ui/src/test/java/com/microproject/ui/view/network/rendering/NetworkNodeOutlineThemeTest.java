/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network.rendering;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Dictionary;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.view.network.NetworkDisplayOptions;
import com.microproject.view.configuration.BarFormat;
import com.microproject.view.configuration.BarStyle;
import com.microproject.view.configuration.BarStyles;

/** Issue #3259: the outline alone carries the shape of a WBS, RBS or network node, so it must be seen. */
class NetworkNodeOutlineThemeTest {
	private static final String CRITICAL = "Pert.critical";
	private static final String TASK = "Pert.task";
	private static final int WIDTH = 160;
	private static final int HEIGHT = 64;

	private boolean originalDark;

	@BeforeEach
	void setUp() {
		FlatLafSupport.initialize();
		originalDark = ThemeManager.isDark();
	}

	@AfterEach
	void restore() throws Exception {
		SwingUtilities.invokeAndWait(() -> ThemeManager.applyTheme(originalDark));
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void everyNodeCategoryHasAVisibleOutline(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(dark);
			List<Executable> checks = new ArrayList<>();
			nodes().forEach((id, node) -> {
				checks.add(() -> assertOutline(id, node));
				for (NetworkDisplayOptions.BoxShape shape : NetworkDisplayOptions.BoxShape.values()) {
					NetworkDisplayOptions.BoxStyle restyled = new NetworkDisplayOptions.BoxStyle(null, shape);
					if (restyled.equals(NetworkDisplayOptions.BoxStyle.DEFAULT)) continue;
					checks.add(() -> {
						node.setBoxStyle(restyled);
						try {
							assertOutline(id + " " + shape, node);
						} finally {
							node.setBoxStyle(NetworkDisplayOptions.BoxStyle.DEFAULT);
						}
					});
				}
			});
			assertAll(dark ? "dark" : "light", checks);
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void criticalOrdinaryAndOtherNodesKeepDifferentColours(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(dark);
			nodes().forEach((id, node) -> {
				if (id.equals(CRITICAL) || id.equals(TASK)) return;
				assertNotEquals(outline(nodes().get(CRITICAL)), outline(node), id + " and critical");
				assertNotEquals(outline(nodes().get(TASK)), outline(node), id + " and task");
			});
			assertNotEquals(outline(nodes().get(CRITICAL)), outline(nodes().get(TASK)));
		});
	}

	@Test
	void lightThemeKeepsItsColours() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(false);
			nodes().forEach((id, node) -> {
				Color expected = id.equals(CRITICAL) ? MicroProjectTheme.tokens().errorColor()
						: id.equals(TASK) ? MicroProjectTheme.tokens().accentColor()
						: MicroProjectTheme.tokens().labelForeground();
				assertEquals(expected, outline(node), id);
			});
		});
	}

	@Test
	void aChosenBorderColourIsKept() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(true);
			nodes().forEach((id, node) -> {
				node.setBoxStyle(new NetworkDisplayOptions.BoxStyle(0xFF00FF, NetworkDisplayOptions.BoxShape.RECTANGLE));
				assertEquals(Color.MAGENTA, outline(node), id);
			});
		});
	}

	@Test
	void paperStaysLightAndAnOpenDiagramFollowsTheTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ThemeManager.applyTheme(false);
			Map<String, FormComponent> nodes = nodes();
			Map<String, int[]> light = new LinkedHashMap<>();
			nodes.forEach((id, node) -> light.put(id, pixels(node)));

			ThemeManager.applyTheme(true);
			nodes.forEach((id, node) -> {
				assertOutline(id + " after switching to dark", node);
				MicroProjectTheme.onPaper(() -> assertArrayEquals(light.get(id), pixels(node), id + " on paper"));
			});

			ThemeManager.applyTheme(false);
			nodes.forEach((id, node) -> assertArrayEquals(light.get(id), pixels(node), id + " back to light"));
		});
	}

	private static Map<String, FormComponent> nodes() {
		Map<String, FormComponent> result = new LinkedHashMap<>();
		for (String category : new String[] { "pert", "WBS", "RBS" }) {
			BarStyles styles = (BarStyles) Dictionary.get(BarStyles.category, category);
			for (BarStyle style : styles.getRows()) {
				BarFormat format = style.getBarFormat();
				if (format.isMain())
					result.put(format.getId(), new FormComponent(List.of(format), 3, false, false));
			}
		}
		assertEquals(9, result.size(), () -> "node categories " + result.keySet());
		return result;
	}

	private static BufferedImage render(FormComponent node) {
		BufferedImage image = new BufferedImage(WIDTH + 40, HEIGHT + 40, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		try {
			graphics.setColor(MicroProjectTheme.tokens().spreadsheetBodyBackground());
			graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
			graphics.translate(20, 20);
			node.paintSelectedBars(graphics, WIDTH - 1, HEIGHT - 1);
		} finally {
			graphics.dispose();
		}
		return image;
	}

	private static int[] pixels(FormComponent node) {
		BufferedImage image = render(node);
		return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
	}

	/** The painted colour that stands out most from the diagram surface: the outline. */
	private static Color outline(FormComponent node) {
		Color surface = MicroProjectTheme.tokens().spreadsheetBodyBackground();
		Color strongest = surface;
		for (int pixel : pixels(node)) {
			Color color = new Color(pixel);
			if (ColorLuminance.contrast(surface, color) > ColorLuminance.contrast(surface, strongest)) strongest = color;
		}
		return strongest;
	}

	private static void assertOutline(String name, FormComponent node) {
		double contrast = ColorLuminance.contrast(MicroProjectTheme.tokens().spreadsheetBodyBackground(), outline(node));
		assertTrue(contrast >= 3.0, () -> name + " outline " + contrast);
	}
}
