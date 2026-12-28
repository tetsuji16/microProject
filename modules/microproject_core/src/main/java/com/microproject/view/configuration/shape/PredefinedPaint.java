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
package com.microproject.view.configuration.shape;

import java.awt.Color;
import java.awt.Rectangle;
import java.awt.TexturePaint;
import java.awt.image.BufferedImage;
import java.util.Map;

/**
 *
 */
public class PredefinedPaint extends TexturePaint {
	private final Color foreground;
	private final Color background;
	private final int width;
	private final int height;
	private final int[] points;
	private final float alphaValue;


	public PredefinedPaint(int width, int height, int[] array) {
		this(width, height, array.clone(), Color.black, Color.white);
	}
	public PredefinedPaint(PredefinedPaint pattern, Color foreground, Color background) {
		this(pattern.width, pattern.height, pattern.points, foreground,
				background);
	}

	private PredefinedPaint(int width, int height, int[] points, Color foreground,
			Color background) {
		super(createTexture(width, height, points, foreground, background),
				new Rectangle(0, 0, width, height));
		this.width = width;
		this.height = height;
		this.foreground = foreground;
		this.background = background;
		this.points = points;
		float sum = 0;
		for (int point : points)
			sum += point;
		alphaValue = (float) Math.pow(sum / points.length, 1.5);
	}

	private static BufferedImage createTexture(int width, int height,
			int[] array, Color foreground, Color background) {
		BufferedImage bufferedImage = new BufferedImage(width, height,BufferedImage.TYPE_INT_ARGB);
		for (int w = 0; w < width; w++) {
			for (int h = 0; h < height; h++) {
				bufferedImage.setRGB(w, h, array[w + h * width] > 0 ? foreground.getRGB() : background.getRGB());
			}
		}
		return bufferedImage;
	}

	private static PredefinedPaint pattern(String... rows) {
		int width = rows[0].length();
		int[] pixels = String.join("", rows).chars().map(c -> c == '#' ? 1 : 0).toArray();
		return new PredefinedPaint(width, rows.length, pixels);
	}

	public static final PredefinedPaint TRANSPARENT = pattern("....", "....", "....", "....");
	public static final PredefinedPaint SOLID = pattern("####", "####", "####", "####");
	public static final PredefinedPaint DEFAULT = pattern("#.#.", ".#.#", "#.#.", ".#.#");
	public static final PredefinedPaint SPACED_DOTS = pattern("#...", "....", "....", "....");
	public static final PredefinedPaint DIAGONAL = pattern("...#", "..#.", ".#..", "#...");
	public static final PredefinedPaint DOT_LINE = pattern("#...", "..#.", "#...", "..#.");
	public static final PredefinedPaint DASH_LINE = pattern("#", "#", ".", ".");
	public static final PredefinedPaint DOT_LINE2 = pattern("#", ".");
	public static final PredefinedPaint VERY_SPACED_DOTS = pattern(
			"#.......", "........", "........", "........", "........", "........", "........", "........");

	private static final Map<String, PredefinedPaint> PAINTS = Map.of(
			"TRANSPARENT", TRANSPARENT, "SOLID", SOLID, "DEFAULT", DEFAULT,
			"SPACED_DOTS", SPACED_DOTS, "VERY_SPACED_DOTS", VERY_SPACED_DOTS,
			"DASH_LINE", DASH_LINE, "DIAGONAL", DIAGONAL, "DOT_LINE2", DOT_LINE2, "DOT_LINE", DOT_LINE);

	public static Map<String, PredefinedPaint> getShapePaints() {
		return PAINTS;
	}

	public static PredefinedPaint find(String key) {
		return key == null ? null : PAINTS.get(key);
	}

	public Color getFallbackColor() {
		return new Color(blend(foreground.getRed(), background.getRed(), alphaValue),
				blend(foreground.getGreen(), background.getGreen(), alphaValue),
				blend(foreground.getBlue(), background.getBlue(), alphaValue));
	}

	private int blend(float foregroundValue, float backgroundValue, float weight) {
		return Math.round(foregroundValue * weight + (1.0f - weight) * backgroundValue);
	}

    
}
