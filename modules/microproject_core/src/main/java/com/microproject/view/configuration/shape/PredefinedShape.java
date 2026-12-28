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

import java.awt.geom.GeneralPath;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.ArrayUtils;

/**
 * 
 */
public class PredefinedShape {
	private String name;
	private double[][] points = null;
	private double[][][] pointGrid = null; 

	public GeneralPath toGeneralPath(double hScale, double vScale, double hShift, double vShift) {
		return toGeneralPath(hScale, vScale, hShift, vShift, true);
	}

	/** The PERT editor can preserve fractional positions in logical coordinates. */
	public GeneralPath toGeneralPath(double hScale, double vScale, double hShift, double vShift, boolean snapToPixels) {
		int count = points != null ? points.length : pointGrid.length;
		GeneralPath path = new GeneralPath(GeneralPath.WIND_EVEN_ODD, count);
		for (int i = 0; i < count; i++) {
			double x = points != null ? hScale * points[i][0] + hShift
					: project(pointGrid[i][0], hScale, vScale, hShift, vShift) + hShift;
			double y = points != null ? vScale * points[i][1] + vShift
					: project(pointGrid[i][1], hScale, vScale, hShift, vShift) + vShift;
			if (snapToPixels) {
				x = r(x);
				y = r(y);
			}
			if (i == 0)
				path.moveTo(x, y);
			else
				path.lineTo(x, y);
		}
		path.closePath();
		return path;
	}

	private static double project(double[] row, double hScale, double vScale, double hShift, double vShift) {
		return hScale * row[0] + vScale * row[1] + hShift * row[2] + vShift * row[3];
	}

	protected PredefinedShape(String name, double[][] points, double hScale, double vScale, double hShift, double vShift) {
		this.name = name;
		this.points = deepClone(points);
		scale(hScale, vScale);
		translate(hShift, vShift);

	}

	protected PredefinedShape(String name, double[][] points) {
		this(name, points, 1.0, 1.0, 0.0, 0.0);
	}

	protected PredefinedShape(String name, double[][][] matrixPoints) {
		this.name = name;
		this.pointGrid = deepClone(matrixPoints);
	}

	private static double[][] deepClone(double[][] array) {
		return array == null ? null : Arrays.stream(array).map(ArrayUtils::clone).toArray(double[][]::new);
	}

	private static double[][][] deepClone(double[][][] array) {
		return array == null ? null : Arrays.stream(array).map(PredefinedShape::deepClone).toArray(double[][][]::new);
	}

	private void scale(double hScale, double vScale) {
		for (int i = 0; i < points.length; i++) {
			points[i][0] *= hScale;
			points[i][1] *= vScale;
		}
	}

	private void translate(double hShift, double vShift) {
		for (int i = 0; i < points.length; i++) {
			points[i][0] += hShift;
			points[i][1] += vShift;
		}
	}
	private static int r(double d) {
		return (int) Math.round(d);
	}

	private static final double rectPoints[][] = new double[][] { { 1, .5 }, { 0, .5 }, { 0, -.5 }, { 1, -.5 }};

	public static final PredefinedShape FULL_HEIGHT = new PredefinedShape("FULL_HEIGHT", rectPoints);

	public static final PredefinedShape HALF_HEIGHT_TOP = new PredefinedShape("HALF_HEIGHT_TOP", rectPoints, 1, .5, 0, -.25);

	public static final PredefinedShape HALF_HEIGHT_BOTTOM = new PredefinedShape("HALF_HEIGHT_BOTTOM", rectPoints, 1, .5, 0, .25);

	public static final PredefinedShape HALF_HEIGHT_CENTER = new PredefinedShape("HALF_HEIGHT_CENTER", rectPoints, 1, .5, 0, 0);

	public static final PredefinedShape QUARTER_HEIGHT_CENTER = new PredefinedShape("QUARTER_HEIGHT_CENTER", rectPoints, 1, .25, 0, 0);

	public static final PredefinedShape SQUARE = new PredefinedShape("SQUARE", new double[][] { { .5, .5 }, { -.5, .5 }, { -.5, -.5 }, { .5, -.5 }

	});

	public static final PredefinedShape DIAMOND = new PredefinedShape("DIAMOND", new double[][] { { 0, -.5 }, { -.5, 0 }, { 0, .5 }, { .5, 0 } });

	public static final PredefinedShape PENTAGON_UP = new PredefinedShape("PENTAGON_UP", new double[][] { { 0, -.5 }, { -.5, 0 }, { -.5, .5 },
			{ .5, .5 }, { .5, 0 } });

	public static final PredefinedShape PENTAGON_DOWN = new PredefinedShape("PENTAGON_DOWN", new double[][] { { 0, .5 }, { -.5, 0 }, { -.5, -.5 },
			{ .5, -.5 }, { .5, 0 } });

	public static final PredefinedShape TRIANGLE_UP = new PredefinedShape("TRIANGLE_UP", new double[][] { { -.5, .5 }, { 0, -.5 }, { .5, .5 }, });

	public static final PredefinedShape TRIANGLE_DOWN = new PredefinedShape("TRIANGLE_DOWN", new double[][] { { -.5, -.5 }, { 0, .5 }, { .5, -.5 }, });

	public static final PredefinedShape TRIANGLE_RIGHT = new PredefinedShape("TRIANGLE_RIGHT",
			new double[][] { { -.5, -.5 }, { -.5, .5 }, { .5, 0 }, });

	public static final PredefinedShape TRIANGLE_LEFT = new PredefinedShape("TRIANGLE_LEFT", new double[][] { { .5, -.5 }, { .5, .5 }, { -.5, 0 }, });

	public static final PredefinedShape ARROW_UP = new PredefinedShape("ARROW_UP", new double[][] { { -.2, .5 }, { -.2, 0 }, { -.5, 0 }, { 0, -.5 },
			{ .5, 0 }, { .2, 0 }, { .2, .5 }, });

	public static final PredefinedShape ARROW_DOWN = new PredefinedShape("ARROW_DOWN", new double[][] { { -.2, -.5 }, { -.2, 0 }, { -.5, 0 },
			{ 0, .5 }, { .5, 0 }, { .2, 0 }, { .2, -.5 }, });

	public static final PredefinedShape LINK_ARROW1 = new PredefinedShape("LINK_ARROW1", new double[][] { { 0, 0 }, { 1, 1 }, { .7, 0 }, { 1, -1 },
			{ 0, 0 }, });

	// pert shapes
	public static final PredefinedShape HEXAGON = new PredefinedShape("HEXAGON", new double[][][] { { { 1, -.25, 0, 0 }, { 0, .5, 0, 0 } },
			{ { 0, .25, 0, 0 }, { 0, .5, 0, 0 } }, { { 0, 0, 0, 0 }, { 0, 0, 0, 0 } }, { { 0, .25, 0, 0 }, { 0, -.5, 0, 0 } },
			{ { 1, -.25, 0, 0 }, { 0, -.5, 0, 0 } }, { { 1, 0, 0, 0 }, { 0, 0, 0, 0 } }, });

	public static final PredefinedShape PARALLELOGRAM = new PredefinedShape("PARALLELOGRAM", new double[][][] { { { 1, 0, 0, 0 }, { 0, -.5, 0, 0 } },
			{ { 0, .25, 0, 0 }, { 0, -.5, 0, 0 } }, { { 0, 0, 0, 0 }, { 0, .5, 0, 0 } }, { { 1, -.25, 0, 0 }, { 0, .5, 0, 0 } }, });

	public static final PredefinedShape[] MIDDLE_LIST = { FULL_HEIGHT, HALF_HEIGHT_TOP, HALF_HEIGHT_BOTTOM, HALF_HEIGHT_CENTER, QUARTER_HEIGHT_CENTER };

	public static final PredefinedShape[] END_LIST = { SQUARE, DIAMOND, PENTAGON_UP, PENTAGON_DOWN, TRIANGLE_UP, TRIANGLE_DOWN, TRIANGLE_RIGHT,
			TRIANGLE_LEFT, ARROW_UP, ARROW_DOWN, LINK_ARROW1 };

	public static final PredefinedShape[] NETWORK_LIST = { FULL_HEIGHT, HEXAGON, PARALLELOGRAM };

	private static final Map<String, PredefinedShape> SHAPES = Stream.of(
			FULL_HEIGHT, HALF_HEIGHT_TOP, HALF_HEIGHT_BOTTOM, HALF_HEIGHT_CENTER, QUARTER_HEIGHT_CENTER,
			SQUARE, DIAMOND, PENTAGON_UP, PENTAGON_DOWN, TRIANGLE_UP, TRIANGLE_DOWN, TRIANGLE_RIGHT,
			TRIANGLE_LEFT, ARROW_UP, ARROW_DOWN, HEXAGON, PARALLELOGRAM, LINK_ARROW1)
			.collect(Collectors.toUnmodifiableMap(shape -> shape.name, shape -> shape));

	public static PredefinedShape find(String key) {
		return key == null ? null : SHAPES.get(key);
	}
}
