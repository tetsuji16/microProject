/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeSet;

import javax.swing.Icon;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/** Issue #3251: no line of a ribbon icon may sink into the dark ribbon. */
class DarkRibbonIconContrastTest {
	private static final double MINIMUM_CONTRAST = 3.0;
	private static final int SIZE = 64;
	/** A part this small is anti-aliasing where two colours meet, not a line. */
	private static final int SMALLEST_PART = 24;
	/** A dim part is readable when this much of its edge lies against a lighter backing. */
	private static final double BACKED_EDGE = 0.35;

	@Test
	void everyRibbonIconLineContrastsWithTheDarkRibbon() throws Exception {
		inTheme(true, () -> {
			Color ribbon = FlatUiSupport.ribbonSurfaceColor();
			List<String> sunken = new ArrayList<>();
			for (String key : ribbonIconKeys()) {
				Icon icon = IconManager.getRibbonIcon(key, SIZE, SIZE);
				if (icon == null) continue;
				BufferedImage painted = paint(icon);
				for (Color surface : new Color[] { ribbon, javax.swing.UIManager.getColor("MicroProject.ribbonCommandHoverBackground") }) {
					String dim = sunkenColour(painted, surface);
					if (dim != null) sunken.add(key + " " + dim);
				}
			}
			assertEquals(List.of(), sunken, "ribbon icons with a line below 3:1 on the dark ribbon");
		});
	}

	@Test
	void theLightThemeKeepsEveryColourOfEveryRibbonIcon() throws Exception {
		inTheme(false, () -> {
			for (String key : ribbonIconKeys())
				if (IconManager.getRibbonIcon(key, SIZE, SIZE) instanceof FlatSVGIcon svg)
					assertNull(svg.getColorFilter(), key);
		});
	}

	/**
	 * Issue #765: a command that is switched off can still be recognised, but is gray and weaker than one that is on.
	 * Each solid pixel is compared; the soft edge of a line has less contrast in both icons.
	 */
	@Test
	void everyDisabledRibbonIconIsGrayAndWeakerButKeepsThreeToOne() throws Exception {
		List<String> problems = new ArrayList<>();
		for (boolean dark : new boolean[] { false, true }) {
			inTheme(dark, () -> {
				Color ribbon = FlatUiSupport.ribbonSurfaceColor();
				for (String key : ribbonIconKeys()) {
					for (int size : new int[] { 16, 20, 32 }) {
						Icon enabled = IconManager.getRibbonIcon(key, size, size);
						if (enabled == null) continue;
						String problem = disabledProblem(paint(enabled, size), paint(IconManager.getRibbonIconDisabled(key, size, size), size), ribbon);
						if (problem != null) problems.add(key + " " + size + " dark=" + dark + ": " + problem);
					}
				}
			});
		}
		assertEquals(List.of(), problems);
	}

	/** Issue #765: the lines on a light fill can still be told from it when the command is off. */
	@Test
	void aDisabledRibbonIconKeepsItsInnerLines() throws Exception {
		List<String> problems = new ArrayList<>();
		for (boolean dark : new boolean[] { false, true }) {
			inTheme(dark, () -> {
				for (String key : ribbonIconKeys()) {
					Icon enabled = IconManager.getRibbonIcon(key, 32, 32);
					if (enabled == null) continue;
					double was = innerContrast(paint(enabled, 32));
					double is = innerContrast(paint(IconManager.getRibbonIconDisabled(key, 32, 32), 32));
					if (was >= 3 && is < 1.65) problems.add(String.format("%s dark=%b: %.2f became %.2f", key, dark, was, is));
				}
			});
		}
		assertEquals(List.of(), problems);
	}

	/** The strongest contrast between two solid places of a glyph that are at most two pixels apart. */
	private static double innerContrast(BufferedImage image) {
		double strongest = 1;
		int last = image.getWidth() - 2;
		for (int across = 0; across < image.getWidth(); across++)
			for (int along = 0; along < last; along++)
				strongest = Math.max(strongest, Math.max(
					solidContrast(image.getRGB(along, across), image.getRGB(along + 2, across)),
					solidContrast(image.getRGB(across, along), image.getRGB(across, along + 2))));
		return strongest;
	}

	private static double solidContrast(int here, int there) {
		return (here >>> 24) < 200 || (there >>> 24) < 200 ? 1 : contrast(new Color(here), new Color(there));
	}

	private static String disabledProblem(BufferedImage enabled, BufferedImage disabled, Color ribbon) {
		for (int y = 0; y < enabled.getHeight(); y++) {
			for (int x = 0; x < enabled.getWidth(); x++) {
				int on = enabled.getRGB(x, y), off = disabled.getRGB(x, y);
				if ((on >>> 24) != (off >>> 24)) return "another shape at " + x + "," + y;
				if ((on >>> 24) < 200) continue;
				Color gray = new Color(off);
				double was = contrast(new Color(on), ribbon), is = contrast(gray, ribbon);
				if (gray.getRed() != gray.getGreen() || gray.getGreen() != gray.getBlue()) return "coloured " + gray;
				// A gray has 256 steps, so allow for one of them.
				if (is < Math.min(was - 0.1, MINIMUM_CONTRAST) || is > was + 0.1 || was > 3.5 && is >= was)
					return String.format("%.2f became %.2f at %d,%d", was, is, x, y);
			}
		}
		return null;
	}

	/** Every icon a command names, and every ribbon or view key, so that a new icon is covered too. */
	private static Set<String> ribbonIconKeys() {
		Set<String> keys = new TreeSet<>();
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menuInternal", Locale.ROOT);
		for (String key : menu.keySet())
			if (key.startsWith("Ribbon") && key.endsWith(".icon")) keys.add(menu.getString(key).trim());
		for (String key : ResourceBundle.getBundle("com.microproject.ui.view.images", Locale.ROOT).keySet())
			if (key.startsWith("ribbon.") || key.startsWith("view")) keys.add(key);
		return keys;
	}

	/** The first colour of a part that is too close to the ribbon and not drawn on something lighter. */
	private static String sunkenColour(BufferedImage image, Color ribbon) {
		boolean[] seen = new boolean[SIZE * SIZE];
		for (int start = 0; start < SIZE * SIZE; start++) {
			if (seen[start] || !dim(image.getRGB(start % SIZE, start / SIZE), ribbon)) continue;
			seen[start] = true;
			var queue = new ArrayDeque<Integer>(List.of(start));
			int area = 0, edge = 0, backed = 0;
			while (!queue.isEmpty()) {
				int at = queue.pop();
				area++;
				int x = at % SIZE, y = at / SIZE;
				for (int[] step : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
					int nx = x + step[0], ny = y + step[1];
					boolean inside = nx >= 0 && ny >= 0 && nx < SIZE && ny < SIZE;
					if (inside && dim(image.getRGB(nx, ny), ribbon)) {
						if (!seen[ny * SIZE + nx]) {
							seen[ny * SIZE + nx] = true;
							queue.add(ny * SIZE + nx);
						}
						continue;
					}
					edge++;
					// Step over the anti-aliased rim to see what lies behind the edge.
					int fx = x + 2 * step[0], fy = y + 2 * step[1];
					if (fx >= 0 && fy >= 0 && fx < SIZE && fy < SIZE) {
						int beyond = image.getRGB(fx, fy);
						if ((beyond >>> 24) >= 200 && contrast(new Color(beyond), ribbon) >= MINIMUM_CONTRAST) backed++;
					}
				}
			}
			if (area >= SMALLEST_PART && backed < edge * BACKED_EDGE)
				return String.format("#%06x", image.getRGB(start % SIZE, start / SIZE) & 0xFFFFFF);
		}
		return null;
	}

	private static boolean dim(int argb, Color ribbon) {
		return (argb >>> 24) >= 200 && contrast(new Color(argb), ribbon) < MINIMUM_CONTRAST;
	}

	private static double contrast(Color left, Color right) {
		double a = ColorLuminance.relativeLuminance(left), b = ColorLuminance.relativeLuminance(right);
		return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
	}

	private static BufferedImage paint(Icon icon) {
		return paint(icon, SIZE);
	}

	private static BufferedImage paint(Icon icon, int size) {
		BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		icon.paintIcon(null, graphics, 0, 0);
		graphics.dispose();
		return image;
	}

	private static void inTheme(boolean dark, Runnable check) throws Exception {
		boolean wasDark = ThemeManager.isDark();
		try {
			SwingUtilities.invokeAndWait(() -> {
				if (dark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
				IconManager.clearCaches();
				check.run();
			});
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (wasDark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
				IconManager.clearCaches();
			});
		}
	}
}
