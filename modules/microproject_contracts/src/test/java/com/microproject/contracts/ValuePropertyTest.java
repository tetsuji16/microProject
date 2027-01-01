// MIT License
// Copyright (c) 2026 microProject
package com.microproject.contracts;

import static org.assertj.core.api.Assertions.assertThat;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

class ValuePropertyTest {
	@Property(tries = 300, seed = "4145")
	void movingPreservesSizeAndCommutesWithFormatting(@ForAll int x, @ForAll int y,
			@ForAll @IntRange(min = 0) int width, @ForAll @IntRange(min = 0) int height,
			@ForAll String text) {
		var value = ValueContractTest.drawing(1, width, height);
		var moved = value.withPosition(x, y);
		assertThat(moved.width()).isEqualTo(width);
		assertThat(moved.height()).isEqualTo(height);
		assertThat(moved.withFormat(5, 6, text)).isEqualTo(value.withFormat(5, 6, text).withPosition(x, y));
	}
}
