/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

/** Drives the shrinker with fake executors, so no display is needed. */
class GuiMonkeyShrinkerTest {
	private static List<JsonNode> steps(int count) {
		List<JsonNode> steps = new ArrayList<>();
		for (int index = 0; index < count; index++) steps.add(JsonNodeFactory.instance.objectNode().put("key", "step-" + index));
		return steps;
	}

	private static GuiMonkeyShrinker.Attempt violated(String id, List<JsonNode> steps) {
		return new GuiMonkeyShrinker.Attempt(new GuiMonkeyViolation(id, 1, "fake"), steps);
	}

	private static GuiMonkeyShrinker.Attempt clean(List<JsonNode> steps) {
		return new GuiMonkeyShrinker.Attempt(null, steps);
	}

	@Test
	void shrinksToTheOneStepThatCausesTheViolation() throws Exception {
		List<JsonNode> original = steps(30);
		JsonNode culprit = original.get(7);
		AtomicInteger runs = new AtomicInteger();
		GuiMonkeyShrinker.Executor executor = candidate -> {
			runs.incrementAndGet();
			return candidate.contains(culprit) ? violated("X", candidate) : clean(candidate);
		};
		GuiMonkeyShrinker.Result result = GuiMonkeyShrinker.shrink(original, violated("X", original), executor, 40, Duration.ofMinutes(10));
		assertEquals(List.of(culprit), result.steps());
		assertEquals(List.of(culprit), result.attempt().effective());
		assertEquals(runs.get(), result.runs());
		assertTrue(result.runs() <= 40, "runs: " + result.runs());
	}

	@Test
	void shrinksToTheTwoStepsThatNeedEachOther() throws Exception {
		List<JsonNode> original = steps(30);
		JsonNode first = original.get(3);
		JsonNode second = original.get(21);
		GuiMonkeyShrinker.Executor executor = candidate ->
			candidate.contains(first) && candidate.contains(second) ? violated("X", candidate) : clean(candidate);
		GuiMonkeyShrinker.Result result = GuiMonkeyShrinker.shrink(original, violated("X", original), executor, 40, Duration.ofMinutes(10));
		assertEquals(List.of(first, second), result.steps());
	}

	@Test
	void aDifferentViolationDoesNotCountAsTheSameOne() throws Exception {
		List<JsonNode> original = steps(8);
		JsonNode culprit = original.get(2);
		// Removing step 5 changes the failure to Y, so step 5 has to stay.
		JsonNode needed = original.get(5);
		GuiMonkeyShrinker.Executor executor = candidate -> {
			if (!candidate.contains(culprit)) return clean(candidate);
			return violated(candidate.contains(needed) ? "X" : "Y", candidate);
		};
		GuiMonkeyShrinker.Result result = GuiMonkeyShrinker.shrink(original, violated("X", original), executor, 40, Duration.ofMinutes(10));
		assertEquals(List.of(culprit, needed), result.steps());
	}

	@Test
	void stopsAtTheRunLimit() throws Exception {
		List<JsonNode> original = steps(30);
		AtomicInteger runs = new AtomicInteger();
		GuiMonkeyShrinker.Executor executor = candidate -> {
			runs.incrementAndGet();
			return clean(candidate);
		};
		GuiMonkeyShrinker.Result result = GuiMonkeyShrinker.shrink(original, violated("X", original), executor, 5, Duration.ofMinutes(10));
		assertEquals(5, runs.get());
		assertEquals(original, result.steps());
	}
}
