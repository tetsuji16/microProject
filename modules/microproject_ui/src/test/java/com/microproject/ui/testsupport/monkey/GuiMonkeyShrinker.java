/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Looks for a shorter step list that still breaks the same invariant. Chunks of steps are removed
 * (half, a quarter, ... one step); every candidate is run from scratch by an {@link Executor}, so a
 * test can drive the search without a display.
 */
public final class GuiMonkeyShrinker {
	/** Runs a step list in a fresh application and reports the first violation, if any. */
	@FunctionalInterface
	public interface Executor {
		Attempt run(List<JsonNode> steps) throws Exception;
	}

	/**
	 * The outcome of one run. {@code effective} is what actually ran: refused steps left out and
	 * closed dialogs written as {@code dialog} steps, so that it replays as a scenario.
	 */
	public record Attempt(GuiMonkeyViolation violation, List<JsonNode> effective) {
	}

	/** The shortest list found, the run that broke it, and the number of runs spent. */
	public record Result(List<JsonNode> steps, Attempt attempt, int runs) {
	}

	private GuiMonkeyShrinker() {
	}

	/**
	 * Shrinks {@code steps}, which broke {@code original}'s invariant. At most {@code maxRuns} runs and
	 * {@code maxTime} are spent; the best list found so far is returned when either runs out.
	 */
	public static Result shrink(List<JsonNode> steps, Attempt original, Executor executor, int maxRuns, Duration maxTime)
			throws Exception {
		String id = original.violation().id();
		long deadline = System.nanoTime() + maxTime.toNanos();
		List<JsonNode> best = List.copyOf(steps);
		Attempt bestAttempt = original;
		int runs = 0;
		int chunk = Math.max(1, best.size() / 2);
		while (true) {
			int start = 0;
			while (start < best.size()) {
				if (runs >= maxRuns || System.nanoTime() >= deadline || best.size() <= 1) {
					return new Result(best, bestAttempt, runs);
				}
				int end = Math.min(best.size(), start + chunk);
				List<JsonNode> candidate = new ArrayList<>(best.subList(0, start));
				candidate.addAll(best.subList(end, best.size()));
				if (candidate.isEmpty()) {
					start = end;
					continue;
				}
				runs++;
				Attempt attempt = executor.run(candidate);
				if (attempt.violation() != null && id.equals(attempt.violation().id())) {
					best = List.copyOf(candidate);
					bestAttempt = attempt;
				} else {
					start = end;
				}
			}
			if (chunk == 1) return new Result(best, bestAttempt, runs);
			chunk = Math.max(1, chunk / 2);
		}
	}
}
