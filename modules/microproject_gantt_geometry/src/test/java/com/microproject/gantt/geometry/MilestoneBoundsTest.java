// MIT License
// Copyright (c) 2026 microProject
package com.microproject.gantt.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;

import org.junit.jupiter.api.Test;

class MilestoneBoundsTest {
	@Test void selectionWidth() {
		assertEquals(new MilestoneBounds(6, 14), MilestoneBounds.at(10, 5, 8));
		assertEquals(new MilestoneBounds(5.5, 14.5), MilestoneBounds.at(10, 9, 4));
	}

	@Test void translationPreservesBothOffsets() {
		Random random = new Random(4155);
		for (int i = 0; i < 2000; i++) {
			double center = random.nextInt() / 8.0;
			double shift = random.nextInt() / 8.0;
			double height = random.nextInt(1000) / 8.0;
			double width = random.nextInt(1000) / 8.0;
			var original = MilestoneBounds.at(center, height, width);
			var moved = MilestoneBounds.at(center + shift, height, width);
			assertEquals(original.left() + shift, moved.left());
			assertEquals(original.right() + shift, moved.right());
			assertEquals(Math.max(height, width), moved.right() - moved.left());
		}
	}
}
