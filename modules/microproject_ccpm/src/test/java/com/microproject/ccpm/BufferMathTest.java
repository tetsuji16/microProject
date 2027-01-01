// MIT License
// Copyright (c) 2026 microProject
package com.microproject.ccpm;

import static com.microproject.ccpm.BufferMath.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;

import org.junit.jupiter.api.Test;

class BufferMathTest {
	@Test void thresholds() {
		var values = List.of(buffer(3, 0), buffer(3, 1), buffer(3, 2), buffer(3, 4));
		assertEquals(List.of(Status.GREEN, Status.AMBER, Status.RED, Status.RED),
			values.stream().map(Measurement::status).toList());
		assertEquals(List.of(3L, 2L, 1L, 0L), values.stream().map(Measurement::remaining).toList());
		assertEquals(0D, buffer(-1, -2).ratio());
		assertEquals(1D, buffer(0, 1).ratio());
		assertEquals(2L, scaled(3, .5));
	}

	@Test void generatedDurationsAreBounded() {
		Random random = new Random(4154);
		for (int i = 0; i < 2000; i++) {
			var result = buffer(random.nextLong(), random.nextLong());
			assertTrue(result.planned() >= 0 && result.consumed() >= 0);
			assertTrue(result.ratio() >= 0 && result.ratio() <= 1);
			assertEquals(result.planned(), result.remaining() + Math.min(result.planned(), result.consumed()));
		}
	}

	@Test void assignmentCapsOrderOverflowAndInterruption() {
		var input = new ResourceBufferInput(7, List.of(new BufferAssignment(3, 9), new BufferAssignment(5, 0)));
		var result = resourceBuffers(List.of(input, new ResourceBufferInput(1, List.of())), .5);
		assertEquals(List.of(7L, 1L), List.copyOf(result.keySet()));
		assertEquals(buffer(4, 2), result.get(7L));
		assertThrows(UnsupportedOperationException.class, result::clear);
		var overflow = new ResourceBufferInput(1, List.of(new BufferAssignment(Long.MAX_VALUE, 0), new BufferAssignment(1, 0)));
		assertThrows(ArithmeticException.class, () -> resourceBuffers(List.of(overflow), 1));
		Thread.currentThread().interrupt();
		try {
			assertThrows(CancellationException.class, () -> resourceBuffers(List.of(input), 1));
			assertTrue(Thread.currentThread().isInterrupted());
		} finally {
			Thread.interrupted();
		}
	}
}
