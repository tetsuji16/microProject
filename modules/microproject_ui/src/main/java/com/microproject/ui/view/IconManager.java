/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.UIManager;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.microproject.util.ClassLoaderUtils;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/**
 * 
 */
public class IconManager {
	protected static ClassLoader classLoader=ClassLoaderUtils.getLocalClassLoader();
	protected static final HashMap<String, ImageIcon> icons = new HashMap<>(128);
	private static final Map<RibbonIconKey, ImageIcon> ribbonIcons = new ConcurrentHashMap<>(64);
	private record RibbonIconKey(String name, int width, int height) { }

	/**
	 * Monochrome ribbon glyphs carry a fixed light-surface ink (for example the brand navy
	 * {@code #1f3b73} or the neutral {@code #5b6573}). On a dark ribbon those inks have too
	 * little contrast, so they are remapped to the ribbon icon ink; the light theme keeps the
	 * intended colour of every asset. The ink is read from the asset itself, so a new glyph
	 * needs no registration here.
	 * <p>
	 * A glyph of several colours keeps its hues: each colour that is too dark for the dark
	 * ribbon, at rest or hovered, is mixed with white just far enough to be read there. Dark
	 * lines drawn on a light fill are left alone, because the fill carries them.
	 */
	private static final double MINIMUM_RIBBON_INK_CONTRAST = 3.0;
	/** The least contrast that a line of a disabled glyph fades to; a little more than 3:1 for rounding. */
	private static final double DISABLED_CONTRAST = 3.1;
	/** The contrast that a line of a disabled glyph keeps with the fill that it is drawn on. */
	private static final double DISABLED_INNER_CONTRAST = 1.8;
	private static final Pattern SVG_COLOUR = Pattern.compile("#([0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b");
	/** Rendering size at which the parts of a glyph of several colours are told apart. */
	private static final int SAMPLE_SIZE = 64;
	/** A part this small is anti-aliasing where two colours meet, not a line. */
	private static final int SMALLEST_SUNKEN_PART = 24;
	/** A dark part reads as it is when this share of its edge lies against something lighter. */
	private static final double BACKED_EDGE_SHARE = 0.35;
	private static final Map<String, Set<Integer>> SUNKEN_COLOURS = new ConcurrentHashMap<>(64);
	private static final Map<String, Integer> MONOCHROME_INKS = new ConcurrentHashMap<>(256);

	/** The theme the cached icons were drawn for, see {@link ThemeManager#getThemeRevision()}. */
	private static int cachedThemeRevision;

	/** Icons are drawn for one theme; the first request after a switch starts over. */
	private static void dropIconsOfPreviousTheme() {
		synchronized (icons) {
			if (cachedThemeRevision != ThemeManager.getThemeRevision())
				clearCaches();
		}
	}

	/** Drops cached icons so theme-dependent rendering is rebuilt. */
	public static void clearCaches() {
		synchronized (icons) {
			cachedThemeRevision = ThemeManager.getThemeRevision();
			icons.clear();
		}
		ribbonIcons.clear();
		SUNKEN_COLOURS.clear();
	}

	public static int cachedIconCount() {
		dropIconsOfPreviousTheme();
		synchronized (icons) {
			return icons.size() + ribbonIcons.size();
		}
	}
	private final static String[] iconPackages = new String[] {
			"com/microproject/ui/view/images/"
			,"com/microproject/ui/view/images/big/"
			,"com/microproject/ui/view/images/ribbon/"
	};
	
	private static URL getIconResource(String iconName) {
		URL result = getIconResourceWithExtension(iconName, ".svg");
		if (result != null)
			return result;
		result = getIconResourceWithExtension(iconName, null);
		return result;
	}

	private static URL getIconResourceWithExtension(String iconName, String extension) {
		String candidate = iconName;
		if (extension != null) {
			int dot = iconName.lastIndexOf('.');
			if (dot >= 0)
				candidate = iconName.substring(0, dot) + extension;
			else
				candidate = iconName + extension;
		}
		URL result = null;
		for (int i = 0; i < iconPackages.length; i++) {
			result = classLoader.getResource(iconPackages[i] + candidate);
			if (result != null)
				break;
		}
		return result;
	}

	private static URL getSizeSpecificRibbonResource(String iconName, int size) {
		if (iconName == null || size <= 0)
			return null;
		int dot = iconName.lastIndexOf('.');
		String baseName = dot >= 0 ? iconName.substring(0, dot) : iconName;
		return getIconResourceWithExtension(baseName + "-" + size + ".svg", null);
	}

	private static ImageIcon createImageIcon(URL url) {
		if (url == null)
			return null;
		if (url.getPath() != null && url.getPath().toLowerCase(Locale.ROOT).endsWith(".svg")) {
			try (InputStream in = url.openStream()) {
				FlatSVGIcon svgIcon = new FlatSVGIcon(in);
				if (!svgIcon.hasFound())
					return null;
				int width = svgIcon.getWidth();
				int height = svgIcon.getHeight();
				if (width <= 0)
					width = svgIcon.getIconWidth();
				if (height <= 0)
					height = svgIcon.getIconHeight();
				if (width <= 0)
					width = 16;
				if (height <= 0)
					height = 16;
				if (url.getPath() != null && url.getPath().contains("/images/")) {
					width = 16;
					height = 16;
					svgIcon = svgIcon.derive(width, height);
				}
				BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
				Graphics2D g2 = image.createGraphics();
				try {
					svgIcon.paintIcon(null, g2, 0, 0);
				} finally {
					g2.dispose();
				}
				return new ImageIcon(image);
			} catch (Throwable ex) {
				// fall back to the raster resource if SVG rendering is unavailable
			}
		}
		return new ImageIcon(url);
	}

	private static ImageIcon createScalableIcon(URL url, int width, int height) {
		if (url == null || url.getPath() == null || !url.getPath().toLowerCase(Locale.ROOT).endsWith(".svg"))
			return null;
		try {
			FlatSVGIcon icon = new FlatSVGIcon(url);
			if (!icon.hasFound())
				return null;
			return icon.derive(width, height);
		} catch (Exception ex) {
			return null;
		}
	}

	private static BufferedImage createRibbonImage(URL url, int width, int height) {
		if (url == null)
			return null;
		if (url.getPath() != null && url.getPath().toLowerCase(Locale.ROOT).endsWith(".svg")) {
			BufferedImage svgImage = createSvgImage(url, width, height);
			if (svgImage != null)
				return svgImage;
		}
		return createRasterImage(url, width, height);
	}

	private static BufferedImage createSvgImage(URL url, int width, int height) {
		try (InputStream in = url.openStream()) {
			FlatSVGIcon svgIcon = new FlatSVGIcon(in);
			if (!svgIcon.hasFound())
				return null;
			FlatSVGIcon sizedIcon = svgIcon.derive(width, height);
			BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g2 = image.createGraphics();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				sizedIcon.paintIcon(null, g2, 0, 0);
			} finally {
				g2.dispose();
			}
			return image;
		} catch (Throwable ex) {
			return null;
		}
	}

	private static BufferedImage createRasterImage(URL url, int width, int height) {
		try (InputStream in = url.openStream()) {
			BufferedImage source = ImageIO.read(in);
			if (source == null)
				return null;
			return scaleToCanvas(source, width, height);
		} catch (Throwable ex) {
			return null;
		}
	}

	static BufferedImage scaleToCanvas(BufferedImage source, int width, int height) {
		if (source == null || width <= 0 || height <= 0)
			return null;
		double scale = Math.min((double) width / source.getWidth(), (double) height / source.getHeight());
		int scaledWidth = Math.max(1, (int) Math.round(source.getWidth() * scale));
		int scaledHeight = Math.max(1, (int) Math.round(source.getHeight() * scale));
		BufferedImage resized = ImageScaling.resize(source, scaledWidth, scaledHeight);
		BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g2 = canvas.createGraphics();
		try {
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			int x = (width - resized.getWidth()) / 2;
			int y = (height - resized.getHeight()) / 2;
			g2.drawImage(resized, x, y, null);
		} finally {
			g2.dispose();
		}
		return canvas;
	}

	private static String getIconName(String key) {
		ResourceBundle bundle = ResourceBundle
				.getBundle("com/microproject/ui/view/images",Locale.getDefault(),classLoader);
		return bundle.getString(key);
	}

	public static String getConfiguredIconName(String key) {
		return getIconName(key);
	}

	public static URL resolveIconResource(String key) {
		String iconName = getIconName(key);
		return iconName == null ? null : getIconResource(iconName);
	}

	public static URL resolveIconResourceByName(String iconName) {
		return iconName == null ? null : getIconResource(iconName);
	}

	public static boolean hasSvgResource(String key) {
		String iconName = getIconName(key);
		return iconName != null && getIconResourceWithExtension(iconName, ".svg") != null;
	}

	static boolean hasSizeSpecificRibbonResource(String key, int size) {
		String iconName = getIconName(key);
		return getSizeSpecificRibbonResource(iconName, size) != null;
	}

	public static URL getURL(String key) {
		String iconName = getIconName(key);
		return iconName == null ? null : getIconResource(iconName);
	}
	
	public static ImageIcon getIcon(String key) {
		dropIconsOfPreviousTheme();
		ImageIcon icon = icons.get(key);
		if (icon == null) {
			String iconName = getIconName(key);
			URL url = iconName == null ? null : getIconResource(iconName);
			if (url == null)
				return null;
			Dimension logicalSize = logicalIconSize(key);
			icon = createScalableIcon(url, logicalSize.width, logicalSize.height);
			if (icon instanceof FlatSVGIcon svgIcon && isTreeExpanderKey(key))
				svgIcon.setColorFilter(new FlatSVGIcon.ColorFilter(IconManager::treeExpanderInk));
			// Toolbars and popup menus borrow ribbon glyphs, so they follow the same dark-theme ink.
			if (icon != null && url.getPath().contains("/images/ribbon/"))
				icon = applyRibbonInk(icon, url);
			if (icon == null)
				icon = createImageIcon(url);
			if (icon == null || icon.getIconWidth() <= 0 || icon.getIconHeight() <= 0) {
				URL fallbackUrl = getIconResourceWithExtension(iconName, null);
				if (fallbackUrl != null && !fallbackUrl.equals(url))
					icon = createImageIcon(fallbackUrl);
			}
			icons.put(key, icon);
		}
		return icon;
	}

	private static boolean isTreeExpanderKey(String key) {
		return "spreadsheet.collapsed.icon".equals(key) || "spreadsheet.expanded.icon".equals(key);
	}

	/**
	 * The outline expanders are drawn in black. The mapping is evaluated on every
	 * paint, so the cached icon follows theme changes: on a dark table the black
	 * ink is replaced by the table foreground, otherwise it is left untouched.
	 */
	private static Color treeExpanderInk(Color source) {
		return treeExpanderInk(source, FlatUiSupport.tableBackground(), FlatUiSupport.tableForeground());
	}

	static Color treeExpanderInk(Color source, Color tableBackground, Color tableForeground) {
		if (source == null || tableForeground == null || (source.getRGB() & 0xFFFFFF) != 0
				|| !ColorLuminance.isDark(tableBackground))
			return source;
		return new Color(tableForeground.getRed(), tableForeground.getGreen(), tableForeground.getBlue(),
			source.getAlpha());
	}

	private static Dimension logicalIconSize(String key) {
		int size = switch (key) {
			case "spreadsheet.leaf.icon", "spreadsheet.emptyleaf.icon",
					"spreadsheet.collapsed.icon", "spreadsheet.expanded.icon" -> 9;
			default -> 16;
		};
		return new Dimension(size, size);
	}
	public static ImageIcon getRibbonIcon(String key) {
		return getRibbonIcon(key,48,48);
	}
	public static ImageIcon getRibbonIcon(String name, int width , int height) {
		dropIconsOfPreviousTheme();
		if (name == null || width <= 0 || height <= 0)
			return null;
		String iconName = getConfiguredIconName(name);
		if (iconName == null)
			return null;
		RibbonIconKey cacheKey = new RibbonIconKey(iconName, width, height);
		return ribbonIcons.computeIfAbsent(cacheKey, key -> createRibbonIcon(iconName, width, height));
	}

	private static ImageIcon createRibbonIcon(String iconName, int width, int height) {
		URL preferredUrl = width == height ? getSizeSpecificRibbonResource(iconName, width) : null;
		if (preferredUrl == null)
			preferredUrl = getIconResourceWithExtension(iconName, ".svg");
		URL fallbackUrl = getIconResourceWithExtension(iconName, null);
		ImageIcon vectorIcon = createScalableIcon(preferredUrl, width, height);
		if (vectorIcon != null)
			return applyRibbonInk(vectorIcon, preferredUrl);
		BufferedImage image = createRibbonImage(preferredUrl, width, height);
		if (image == null)
			image = createRibbonImage(fallbackUrl, width, height);
		return image == null ? null : applyRibbonInk(new ImageIcon(image), preferredUrl != null ? preferredUrl : fallbackUrl);
	}

	/** Maps the light-only inks of a glyph to colours that can be read on the dark ribbon. */
	private static ImageIcon applyRibbonInk(ImageIcon icon, URL resource) {
		if (!FlatUiSupport.isDarkTheme())
			return icon;
		int sourceInk = monochromeInkOf(resource);
		if (sourceInk < 0) {
			if (icon instanceof FlatSVGIcon svgIcon) {
				Set<Integer> sunken = sunkenColoursOf(resource);
				if (!sunken.isEmpty())
					svgIcon.setColorFilter(new FlatSVGIcon.ColorFilter(source -> source != null
						&& sunken.contains(source.getRGB() & 0xFFFFFF) ? liftForRibbon(source) : source));
			}
			return icon;
		}
		if (ribbonContrast(sourceInk) >= MINIMUM_RIBBON_INK_CONTRAST)
			return icon;
		// These glyphs are monochrome; keep their neutral ink instead of introducing a hue.
		Color ribbonInk = FlatUiSupport.ribbonIconColor();
		int gray = (int) Math.round(0.2126 * ribbonInk.getRed() + 0.7152 * ribbonInk.getGreen()
			+ 0.0722 * ribbonInk.getBlue());
		Color ink = new Color(gray, gray, gray);
		if (icon instanceof FlatSVGIcon svgIcon) {
			svgIcon.setColorFilter(new FlatSVGIcon.ColorFilter(source -> isInk(source, sourceInk) ? ink : source));
			return svgIcon;
		}
		BufferedImage image = toBufferedImage(icon.getImage());
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if (isInk(new Color(argb), sourceInk))
					image.setRGB(x, y, (argb & 0xFF000000) | (ink.getRGB() & 0xFFFFFF));
			}
		}
		return new ImageIcon(image);
	}

	/**
	 * The declared colours of the asset that form a part too dark for the ribbon and not drawn on
	 * something lighter. The answer depends on the theme, so it is dropped with the icon caches.
	 */
	private static Set<Integer> sunkenColoursOf(URL resource) {
		return SUNKEN_COLOURS.computeIfAbsent(resource.toExternalForm(), key -> {
			FlatSVGIcon glyph = createScalableIcon(resource, SAMPLE_SIZE, SAMPLE_SIZE) instanceof FlatSVGIcon svg ? svg : null;
			if (glyph == null)
				return Set.of();
			BufferedImage image = new BufferedImage(SAMPLE_SIZE, SAMPLE_SIZE, BufferedImage.TYPE_INT_ARGB);
			Graphics2D graphics = image.createGraphics();
			glyph.paintIcon(null, graphics, 0, 0);
			graphics.dispose();
			return sunkenColours(image);
		});
	}

	private static Set<Integer> sunkenColours(BufferedImage image) {
		Set<Integer> result = new HashSet<>();
		boolean[] seen = new boolean[SAMPLE_SIZE * SAMPLE_SIZE];
		int[][] steps = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
		for (int start = 0; start < seen.length; start++) {
			if (seen[start] || !sunken(image, start % SAMPLE_SIZE, start / SAMPLE_SIZE))
				continue;
			seen[start] = true;
			Deque<Integer> queue = new ArrayDeque<>(List.of(start));
			Set<Integer> colours = new HashSet<>();
			int area = 0;
			int edge = 0;
			int backed = 0;
			while (!queue.isEmpty()) {
				int at = queue.pop();
				int x = at % SAMPLE_SIZE;
				int y = at / SAMPLE_SIZE;
				area++;
				colours.add(image.getRGB(x, y) & 0xFFFFFF);
				for (int[] step : steps) {
					if (sunken(image, x + step[0], y + step[1])) {
						int next = at + step[0] + step[1] * SAMPLE_SIZE;
						if (!seen[next]) {
							seen[next] = true;
							queue.add(next);
						}
						continue;
					}
					edge++;
					// Two pixels out, past the anti-aliased rim, lies what the edge is drawn on.
					if (lighterBacking(image, x + 2 * step[0], y + 2 * step[1]))
						backed++;
				}
			}
			if (area >= SMALLEST_SUNKEN_PART && backed < edge * BACKED_EDGE_SHARE)
				result.addAll(colours);
		}
		return result;
	}

	private static boolean sunken(BufferedImage image, int x, int y) {
		if (x < 0 || y < 0 || x >= SAMPLE_SIZE || y >= SAMPLE_SIZE)
			return false;
		int argb = image.getRGB(x, y);
		return (argb >>> 24) >= 200 && ribbonContrast(argb & 0xFFFFFF) < MINIMUM_RIBBON_INK_CONTRAST;
	}

	private static boolean lighterBacking(BufferedImage image, int x, int y) {
		if (x < 0 || y < 0 || x >= SAMPLE_SIZE || y >= SAMPLE_SIZE)
			return false;
		int argb = image.getRGB(x, y);
		return (argb >>> 24) >= 200 && ribbonContrast(argb & 0xFFFFFF) >= MINIMUM_RIBBON_INK_CONTRAST;
	}

	private static Color liftForRibbon(Color source) {
		if (source == null || ribbonContrast(source.getRGB() & 0xFFFFFF) >= MINIMUM_RIBBON_INK_CONTRAST)
			return source;
		Color lifted = source;
		for (int step = 1; step <= 20 && ribbonContrast(lifted.getRGB() & 0xFFFFFF) < MINIMUM_RIBBON_INK_CONTRAST; step++) {
			double white = step / 20.0;
			lifted = new Color((int) Math.round(source.getRed() + (255 - source.getRed()) * white),
				(int) Math.round(source.getGreen() + (255 - source.getGreen()) * white),
				(int) Math.round(source.getBlue() + (255 - source.getBlue()) * white), source.getAlpha());
		}
		return lifted;
	}

	/**
	 * The single ink of the asset behind {@code resource}, or -1 when the asset uses several
	 * colours (an illustration) or cannot be read. Raster assets count as monochrome only when
	 * every opaque pixel shares one colour.
	 */
	private static int monochromeInkOf(URL resource) {
		if (resource == null)
			return -1;
		return MONOCHROME_INKS.computeIfAbsent(resource.toExternalForm(),
			key -> detectMonochromeInk(resource));
	}

	private static int detectMonochromeInk(URL resource) {
		String path = resource.getPath();
		if (path == null)
			return -1;
		try {
			if (path.toLowerCase(Locale.ROOT).endsWith(".svg")) {
				try (InputStream stream = resource.openStream()) {
					return singleInk(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
				}
			}
			return singleInk(ImageIO.read(resource));
		} catch (IOException | RuntimeException failure) {
			return -1;
		}
	}

	private static int singleInk(String svg) {
		Matcher matcher = SVG_COLOUR.matcher(svg);
		int ink = -1;
		while (matcher.find()) {
			int colour = svgColour(matcher.group(1));
			if (ink < 0)
				ink = colour;
			else if (ink != colour)
				return -1;
		}
		return ink;
	}

	private static int singleInk(BufferedImage image) {
		if (image == null)
			return -1;
		int ink = -1;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if ((argb >>> 24) < 128)
					continue;
				int colour = argb & 0xFFFFFF;
				if (ink < 0)
					ink = colour;
				else if (ink != colour)
					return -1;
			}
		}
		return ink;
	}

	private static int svgColour(String value) {
		if (value.length() == 3) {
			StringBuilder expanded = new StringBuilder(6);
			for (int index = 0; index < 3; index++)
				expanded.append(value.charAt(index)).append(value.charAt(index));
			value = expanded.toString();
		}
		return Integer.parseInt(value, 16);
	}

	/** The lower of the contrasts on the ribbon at rest and under the pointer. */
	private static double ribbonContrast(int rgb) {
		Color ink = new Color(rgb);
		double rest = contrast(ink, FlatUiSupport.ribbonSurfaceColor());
		Color hover = UIManager.getColor("MicroProject.ribbonCommandHoverBackground");
		return hover == null ? rest : Math.min(rest, contrast(ink, hover));
	}

	private static double contrast(Color left, Color right) {
		double a = ColorLuminance.relativeLuminance(left);
		double b = ColorLuminance.relativeLuminance(right);
		return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
	}

	private static boolean isInk(Color color, int ink) {
		return color != null && (color.getRGB() & 0xFFFFFF) == ink;
	}

	/** Creates a themed state variant while preserving the source alpha. */
	public static ImageIcon getRibbonIconTinted(String name, int width, int height, Color color) {
		if (name == null || color == null || width <= 0 || height <= 0)
			return null;
		ImageIcon source = getRibbonIcon(name, width, height);
		if (source instanceof FlatSVGIcon svgIcon)
			return new ScalableRibbonStateIcon(svgIcon, color);
		BufferedImage image = source == null ? null : toBufferedImage(source.getImage());
		if (image == null)
			return null;
		return new ImageIcon(transformRibbonIconState(image, color));
	}

	/** The glyph in gray, for a command that is switched off. */
	public static ImageIcon getRibbonIconDisabled(String name, int width, int height) {
		if (name == null || width <= 0 || height <= 0 || getConfiguredIconName(name) == null)
			return null;
		ImageIcon source = getRibbonIcon(name, width, height);
		if (source instanceof FlatSVGIcon svgIcon)
			return new ScalableRibbonStateIcon(svgIcon, null);
		BufferedImage image = source == null ? null : toBufferedImage(source.getImage());
		if (image == null)
			return null;
		return new ImageIcon(transformRibbonIconState(image, null));
	}

	/**
	 * The gray of a colour in a disabled icon: a line keeps the contrast with the ribbon that it needs to be seen
	 * and loses most of the rest, so the glyph is weaker than the enabled one (issue #765).
	 */
	private static int disabledGray(int rgb, Color ribbon, double kept) {
		double surface = ColorLuminance.relativeLuminance(ribbon) + 0.05;
		double colour = ColorLuminance.relativeLuminance(new Color(rgb)) + 0.05;
		double faded = fade(Math.max(surface, colour) / Math.min(surface, colour), kept);
		double luminance = (colour > surface ? surface * faded : surface / faded) - 0.05;
		double channel = luminance <= 0.0031308 ? 12.92 * luminance : 1.055 * Math.pow(luminance, 1 / 2.4) - 0.055;
		int gray = Math.max(0, Math.min(255, (int) Math.round(channel * 255)));
		return (gray << 16) | (gray << 8) | gray;
	}

	private static double fade(double contrast, double kept) {
		return Math.min(contrast, DISABLED_CONTRAST + (contrast - DISABLED_CONTRAST) * kept);
	}

	/**
	 * The share of its contrast that a disabled glyph keeps. A glyph with a light fill behind darker lines, as in the
	 * dark theme, keeps more of it; otherwise the lines would sink into the fill.
	 */
	private static double keptContrast(BufferedImage glyph, Color ribbon) {
		Map<Integer, Integer> counts = new HashMap<>();
		int solid = 0;
		for (int y = 0; y < glyph.getHeight(); y++) {
			for (int x = 0; x < glyph.getWidth(); x++) {
				if ((glyph.getRGB(x, y) >>> 24) < 200) continue;
				counts.merge(glyph.getRGB(x, y) & 0xFFFFFF, 1, Integer::sum);
				solid++;
			}
		}
		double least = Double.MAX_VALUE, most = 1;
		for (Map.Entry<Integer, Integer> colour : counts.entrySet()) {
			if (colour.getValue() * 50 < solid) continue;
			double contrast = ColorLuminance.contrast(new Color(colour.getKey()), ribbon);
			least = Math.min(least, contrast);
			most = Math.max(most, contrast);
		}
		double kept = 0.15;
		while (kept < 0.3 && fade(most, kept) < DISABLED_INNER_CONTRAST * fade(least, kept)) kept += 0.05;
		return kept;
	}

	private static BufferedImage transformRibbonIconState(BufferedImage source, Color tint) {
		BufferedImage transformed = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Color ribbon = FlatUiSupport.ribbonSurfaceColor();
		double kept = tint == null ? keptContrast(source, ribbon) : 0;
		Map<Integer, Integer> grays = new HashMap<>();
		for (int y = 0; y < source.getHeight(); y++) {
			for (int x = 0; x < source.getWidth(); x++) {
				int argb = source.getRGB(x, y);
				int alpha = (argb >>> 24) & 0xff;
				if (alpha == 0)
					continue;
				if (tint != null) {
					transformed.setRGB(x, y, (alpha << 24) | (tint.getRed() << 16) | (tint.getGreen() << 8) | tint.getBlue());
					continue;
				}
				int gray = grays.computeIfAbsent(argb & 0xFFFFFF, rgb -> disabledGray(rgb, ribbon, kept));
				transformed.setRGB(x, y, (alpha << 24) | gray);
			}
		}
		return transformed;
	}

	private static final class ScalableRibbonStateIcon extends ImageIcon {
		private static final long serialVersionUID = 3117251979455466892L;

		private final FlatSVGIcon source;
		private final Color tint;
		private volatile BufferedImage logicalImage;

		private ScalableRibbonStateIcon(FlatSVGIcon source, Color tint) {
			this.source = source;
			this.tint = tint;
		}

		@Override
		public int getIconWidth() {
			return source.getIconWidth();
		}

		@Override
		public int getIconHeight() {
			return source.getIconHeight();
		}

		@Override
		public Image getImage() {
			BufferedImage image = logicalImage;
			if (image != null)
				return image;
			synchronized (this) {
				image = logicalImage;
				if (image == null) {
					BufferedImage rendered = new BufferedImage(getIconWidth(), getIconHeight(), BufferedImage.TYPE_INT_ARGB);
					Graphics2D renderer = rendered.createGraphics();
					try {
						source.paintIcon(null, renderer, 0, 0);
					} finally {
						renderer.dispose();
					}
					logicalImage = image = transformRibbonIconState(rendered, tint);
				}
			}
			return image;
		}

		@Override
		public void paintIcon(Component component, Graphics graphics, int x, int y) {
			if (!(graphics instanceof Graphics2D graphics2D)) {
				graphics.drawImage(getImage(), x, y, component);
				return;
			}
			AffineTransform transform = graphics2D.getTransform();
			double scaleX = Math.hypot(transform.getScaleX(), transform.getShearY());
			double scaleY = Math.hypot(transform.getShearX(), transform.getScaleY());
			if (!Double.isFinite(scaleX) || scaleX <= 0d) scaleX = 1d;
			if (!Double.isFinite(scaleY) || scaleY <= 0d) scaleY = 1d;
			int pixelWidth = Math.max(1, (int) Math.ceil(getIconWidth() * scaleX));
			int pixelHeight = Math.max(1, (int) Math.ceil(getIconHeight() * scaleY));
			BufferedImage surface = new BufferedImage(pixelWidth, pixelHeight, BufferedImage.TYPE_INT_ARGB);
			Graphics2D renderer = surface.createGraphics();
			try {
				renderer.setRenderingHints(graphics2D.getRenderingHints());
				renderer.scale((double) pixelWidth / getIconWidth(), (double) pixelHeight / getIconHeight());
				source.paintIcon(component, renderer, 0, 0);
			} finally {
				renderer.dispose();
			}
			graphics2D.drawImage(transformRibbonIconState(surface, tint), x, y, getIconWidth(), getIconHeight(), null);
		}
	}

	private static BufferedImage toBufferedImage(Image image) {
		if (image instanceof BufferedImage)
			return (BufferedImage) image;
		if (image == null)
			return null;
		int width = image.getWidth(null);
		int height = image.getHeight(null);
		if (width <= 0 || height <= 0)
			return null;
		BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g2 = canvas.createGraphics();
		try {
			g2.drawImage(image, 0, 0, null);
		} finally {
			g2.dispose();
		}
		return canvas;
	}

	public static ImageIcon getHalfSizedIcon(String key) {
		ImageIcon icon = getIcon(key);
		if (icon instanceof FlatSVGIcon svgIcon)
			return svgIcon.derive(Math.max(1, icon.getIconWidth() / 2), Math.max(1, icon.getIconHeight() / 2));
		BufferedImage image = toBufferedImage(icon.getImage());
		if (image == null)
			return null;
		BufferedImage resized = ImageScaling.resize(image,
				Math.max(1, icon.getIconWidth() / 2), Math.max(1, icon.getIconHeight() / 2));
		return new ImageIcon(resized);
	}
	
	
	public static Image getImage(String key) {
		ImageIcon icon=getIcon(key);
		if (icon==null) return null;
		else return icon.getImage();
	}
	
	
	

}

