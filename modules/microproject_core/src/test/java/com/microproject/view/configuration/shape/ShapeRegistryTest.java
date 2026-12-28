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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.Color;

import org.junit.jupiter.api.Test;

class ShapeRegistryTest {
	@Test
	void configuredNamesKeepTheirOriginalInstances() throws ReflectiveOperationException {
		var colors = Colors.getColors();
		assertEquals(151, colors.size());
		for (var entry : colors.entrySet())
			assertSame(Colors.class.getField(entry.getKey()).get(null), entry.getValue());
		assertThrows(UnsupportedOperationException.class, colors::clear);
		assertNull(colors.get("PALE_YELLOW"));
		assertNull(colors.get("NOT_TOO_DARK_GRAY"));
		for (var field : PredefinedShape.class.getFields()) {
			if (field.getType() == PredefinedShape.class)
				assertSame(field.get(null), PredefinedShape.find(field.getName()));
		}
		assertNull(PredefinedShape.find(null));
		assertNull(PredefinedShape.find("unknown"));
	}

	@Test
	void builtInPaintsRetainTheExactPixelMasks() {
		assertEquals(9, PredefinedPaint.getShapePaints().size());
		assertMask("SOLID", 4, "1111111111111111");
		assertMask("TRANSPARENT", 4, "0000000000000000");
		assertMask("DEFAULT", 4, "1010010110100101");
		assertMask("SPACED_DOTS", 4, "1000000000000000");
		assertMask("VERY_SPACED_DOTS", 8, "1" + "0".repeat(63));
		assertMask("DASH_LINE", 1, "1100");
		assertMask("DOT_LINE", 4, "1000001010000010");
		assertMask("DOT_LINE2", 1, "10");
		assertMask("DIAGONAL", 4, "0001001001001000");
		assertNull(PredefinedPaint.find(null));
	}

	@Test
	void recoloringUsesTheMaskCapturedWhenThePatternWasConstructed() {
		int[] pixels = {1, 0};
		var original = new PredefinedPaint(2, 1, pixels);
		pixels[0] = 0;
		pixels[1] = 1;
		var colored = new PredefinedPaint(original, Color.RED, Color.BLUE);
		assertEquals(Color.BLACK.getRGB(), original.getImage().getRGB(0, 0));
		assertEquals(Color.RED.getRGB(), colored.getImage().getRGB(0, 0));
		assertEquals(Color.BLUE.getRGB(), colored.getImage().getRGB(1, 0));
	}

	private static void assertMask(String name, int width, String mask) {
		var image = new PredefinedPaint(PredefinedPaint.find(name), Color.RED, Color.BLUE).getImage();
		assertEquals(width, image.getWidth());
		assertEquals(mask.length(), width * image.getHeight());
		for (int i = 0; i < mask.length(); i++) {
			Color expected = mask.charAt(i) == '1' ? Color.RED : Color.BLUE;
			assertEquals(expected.getRGB(), image.getRGB(i % width, i / width), name + " pixel " + i);
		}
	}
}
