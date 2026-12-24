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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

class BarNameLayoutTest {
	private static final FontMetrics METRICS = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()
		.getFontMetrics(new Font(Font.DIALOG, Font.PLAIN, 12));

	@Test
	void aNameThatFitsStandsInTheBarAndALongerOneBesideIt() {
		String text = "Integration test";
		int width = METRICS.stringWidth(text);
		BarNameLayout.Name inside = place(text, 100, 100 + width + 16, 1000);
		assertTrue(inside.inside());
		assertEquals(108, inside.x());
		BarNameLayout.Name beside = place(text, 100, 100 + width + 15, 1000);
		assertFalse(beside.inside());
		assertEquals(List.of(text), beside.lines());
		assertEquals(100 + width + 15 + BarNameLayout.GAP, beside.x());
	}

	@Test
	void aNameWithoutRoomOnTheRightGoesToTheLeftOfTheBar() {
		BarNameLayout.Name name = place("Integration test", 900, 950, 1000);
		assertFalse(name.inside());
		assertEquals(List.of("Integration test"), name.lines());
		assertTrue(name.x() >= 0 && name.x() + name.width() <= 900 - BarNameLayout.GAP);
	}

	@Test
	void namesUseTheAllowedLinesBeforeTheyAreCut() {
		BarNameLayout.Name name = BarNameLayout.place("Review of the integration test results", METRICS, 0, 20, 8, true, 3, 0, 1000);
		assertTrue(name.lines().size() > 1 && name.lines().size() <= 3, name.toString());
		assertEquals("Review of the integration test results", String.join(" ", name.lines()));
	}

	@Test
	void namesBesideBarsNeverMeetAnotherBarOrName() {
		Random random = new Random(3145);
		for (int round = 0; round < 200; round++) {
			for (boolean separate : new boolean[]{true, false}) {
				List<List<BarNameLayout.Item>> lanes = new ArrayList<>();
				for (int index = 0; index < 30; index++) {
					int left = random.nextInt(900);
					int right = left + 8 + random.nextInt(200);
					BarNameLayout.Name name = place("Task " + "x".repeat(random.nextInt(20)), left, right, 1000);
					BarNameLayout.addToLane(lanes, BarNameLayout.Item.of(left, right, left, right, name), separate);
				}
				for (List<BarNameLayout.Item> lane : lanes)
					for (BarNameLayout.Item one : lane)
						for (BarNameLayout.Item other : lane)
							if (one != other && (separate || !one.inside() || !other.inside()))
								assertTrue(one.right() <= other.left() || other.right() <= one.left(), one + " meets " + other);
			}
		}
	}

	private static BarNameLayout.Name place(String text, int left, int right, int maxX) {
		return BarNameLayout.place(text, METRICS, left, right, 8, true, 1, 0, maxX);
	}
}
