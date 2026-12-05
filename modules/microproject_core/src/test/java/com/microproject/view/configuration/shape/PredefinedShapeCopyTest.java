/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.view.configuration.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.geom.GeneralPath;
import java.awt.geom.PathIterator;

import org.junit.jupiter.api.Test;

/** Characterizes how PredefinedShape copies its point arrays (issue #1976). */
class PredefinedShapeCopyTest {
	private static double[] firstTwoPoints(GeneralPath path) {
		double[] out = new double[4];
		double[] coords = new double[6];
		PathIterator it = path.getPathIterator(null);
		for (int i = 0; i < 2; i++) {
			it.currentSegment(coords);
			out[2 * i] = coords[0];
			out[2 * i + 1] = coords[1];
			it.next();
		}
		return out;
	}

	@Test
	void twoDimensionalPointsAreDeepCopiedAndScaledWithoutTouchingTheSource() {
		double[][] source = { { 1, 0.5 }, { 0, 0.5 }, { 0, -0.5 } };
		PredefinedShape scaled = new PredefinedShape("t", source, 100, 40, 10, 20);
		assertEquals(1.0, source[0][0]);
		assertEquals(0.5, source[0][1]);

		source[0][0] = 999;
		source[1][1] = 999;
		double[] p = firstTwoPoints(scaled.toGeneralPath(1, 1, 0, 0));
		// first point: x = 1*100+10, y = 0.5*40+20; second point: x = 10, y = 40
		assertEquals(110.0, p[0]);
		assertEquals(40.0, p[1]);
		assertEquals(10.0, p[2]);
		assertEquals(40.0, p[3]);
	}

	@Test
	void sharedSourceCanBeReusedByDifferentlyScaledShapes() {
		double[][] source = { { 1, 0.5 }, { 0, 0.5 }, { 0, -0.5 } };
		PredefinedShape a = new PredefinedShape("a", source, 1, 1, 0, 0);
		PredefinedShape b = new PredefinedShape("b", source, 1, 0.5, 0, -0.25);
		assertEquals(40.0, firstTwoPoints(a.toGeneralPath(10, 80, 0, 0))[1]);
		assertEquals(0.0, firstTwoPoints(b.toGeneralPath(10, 80, 0, 0))[1]);
	}

	@Test
	void threeDimensionalGridIsDeepCopiedForNByTwoMatrices() {
		double[][][] source = {
				{ { 1, 0, 0, 0 }, { 0, 1, 0, 0 } },
				{ { 1, 0, 0, 0 }, { 0, 0, 1, 0 } },
		};
		PredefinedShape shape = new PredefinedShape("g", source);
		source[0][0][0] = 999;
		source[1][1][2] = 999;
		double[] p = firstTwoPoints(shape.toGeneralPath(10, 20, 3, 4));
		assertEquals(13.0, p[0]);
		assertEquals(24.0, p[1]);
		assertEquals(13.0, p[2]);
		assertEquals(7.0, p[3]);
	}
}
