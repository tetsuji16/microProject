/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

import static org.junit.jupiter.api.Assertions.fail;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Random GUI runs: for each seed, generated steps run in a real main window with the invariants of
 * {@link GuiMonkeyInvariants} checked after every step. A violation is shrunk and written to
 * {@code <artifacts>/monkey/seed-<n>/} as {@code repro.json} and {@code minimal.json}, scenarios that
 * {@code guiScenario} can run. Properties: {@code microproject.gui.monkey.seed} (one seed),
 * {@code .seeds} (1 to N) and {@code .steps} (default 30).
 */
class GuiMonkeyAcceptanceTest {
	static final String SEED_PROPERTY = "microproject.gui.monkey.seed";
	static final String SEEDS_PROPERTY = "microproject.gui.monkey.seeds";
	static final String STEPS_PROPERTY = "microproject.gui.monkey.steps";
	private static final int DEFAULT_STEPS = 30;
	private static final int SHRINK_RUNS = 40;
	private static final Duration SHRINK_TIME = Duration.ofMinutes(10);
	private static final Duration SEED_TIME = Duration.ofMinutes(30);
	private static final ObjectMapper MAPPER = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
	/** Eight tasks in two levels, with two finish-to-start links. */
	private static final String FIXTURE = """
		{ "tasks": [
			{ "name": "Phase 1", "outlineLevel": 1 },
			{ "name": "Design", "durationDays": 2, "outlineLevel": 2 },
			{ "name": "Build", "durationDays": 3, "outlineLevel": 2 },
			{ "name": "Test", "durationDays": 1, "outlineLevel": 2 },
			{ "name": "Phase 2", "outlineLevel": 1 },
			{ "name": "Deploy", "durationDays": 2, "outlineLevel": 2 },
			{ "name": "Train", "durationDays": 3, "outlineLevel": 2 },
			{ "name": "Review", "durationDays": 1, "outlineLevel": 1 }
		], "links": [
			{ "from": "Design", "to": "Build" },
			{ "from": "Deploy", "to": "Train" }
		] }""";
	private static final List<Map<String, Object>> SUMMARY = new ArrayList<>();

	@TestFactory
	@Timeout(value = 30, unit = java.util.concurrent.TimeUnit.MINUTES)
	Stream<DynamicTest> randomRuns() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		List<GuiMonkeyGenerator.Command> commands = loadCommands();
		int steps = Integer.getInteger(STEPS_PROPERTY, DEFAULT_STEPS);
		long[] seeds = seeds();
		return LongStream.of(seeds).mapToObj(seed -> DynamicTest.dynamicTest("seed " + seed, () -> runSeed(seed, steps, commands)));
	}

	private static long[] seeds() {
		String single = System.getProperty(SEED_PROPERTY);
		if (single != null && !single.isBlank()) return new long[] {Long.parseLong(single.trim())};
		String many = System.getProperty(SEEDS_PROPERTY);
		if (many != null && !many.isBlank()) return LongStream.rangeClosed(1, Long.parseLong(many.trim())).toArray();
		return new long[] {1L};
	}

	private static List<GuiMonkeyGenerator.Command> loadCommands() throws IOException {
		Properties menu = new Properties();
		try (InputStream in = GuiMonkeyAcceptanceTest.class.getResourceAsStream("/com/microproject/ui/menu/menuInternal.properties")) {
			if (in == null) throw new IllegalStateException("menuInternal.properties is not on the classpath");
			menu.load(in);
		}
		try (InputStream in = GuiMonkeyAcceptanceTest.class.getResourceAsStream("/monkey/commands.json")) {
			if (in == null) throw new IllegalStateException("monkey/commands.json is not on the classpath");
			try (Reader reader = new java.io.InputStreamReader(in, StandardCharsets.UTF_8)) {
				return GuiMonkeyGenerator.loadCommands(reader, menu);
			}
		}
	}

	private void runSeed(long seed, int stepCount, List<GuiMonkeyGenerator.Command> commands) throws Exception {
		long started = System.nanoTime();
		JsonNode fixture = MAPPER.readTree(FIXTURE);
		List<JsonNode> steps = GuiMonkeyGenerator.generate(seed, stepCount, commands);
		GuiMonkeyRun first = new GuiMonkeyRun();
		GuiMonkeyShrinker.Attempt attempt = first.execute("monkey-seed-" + seed, fixture, steps, true);
		Map<String, Object> entry = new LinkedHashMap<>();
		entry.put("seed", seed);
		entry.put("steps", stepCount);
		entry.put("refusedSteps", first.refused());
		entry.put("dialogs", first.dialogs());
		if (attempt.violation() == null) {
			entry.put("violation", null);
			record(entry, started);
			return;
		}
		GuiMonkeyViolation violation = attempt.violation();
		entry.put("violation", violation.id());
		entry.put("step", violation.step());
		entry.put("detail", violation.detail());
		GuiMonkeyShrinker.Executor executor = candidate -> new GuiMonkeyRun().execute("monkey-seed-" + seed + "-shrink", fixture, candidate, false);
		GuiMonkeyShrinker.Result shrunk = GuiMonkeyShrinker.shrink(steps, attempt, executor, SHRINK_RUNS, SHRINK_TIME);
		entry.put("minimalSteps", shrunk.steps().size());
		entry.put("minimalEffectiveSteps", shrunk.attempt().effective().size());
		entry.put("shrinkRuns", shrunk.runs());
		entry.put("minimalDetail", shrunk.attempt().violation().detail());
		Path directory = monkeyDirectory().resolve("seed-" + seed);
		Files.createDirectories(directory);
		write(directory.resolve("repro.json"), scenario("monkey-seed-" + seed + "-repro", seed, fixture, attempt.effective(), violation));
		write(directory.resolve("minimal.json"), scenario("monkey-seed-" + seed + "-minimal", seed, fixture,
			shrunk.attempt().effective(), shrunk.attempt().violation()));
		entry.put("scenarioDirectory", directory.toString());
		record(entry, started);
		fail("seed " + seed + " broke " + violation.id() + " after step " + violation.step() + ": " + violation.detail()
			+ " (minimal: " + shrunk.attempt().effective().size() + " steps in " + directory.resolve("minimal.json") + ")");
	}

	/** The steps that ran, plus a final {@code invariant} step for the conditions a scenario cannot see itself. */
	private static ObjectNode scenario(String name, long seed, JsonNode fixture, List<JsonNode> effective, GuiMonkeyViolation violation) {
		ObjectNode root = MAPPER.createObjectNode();
		root.put("name", name);
		root.put("description", "Random GUI run, seed " + seed + ": breaks " + violation.id() + ". " + violation.detail());
		root.set("fixture", fixture);
		ArrayNode array = root.putArray("steps");
		effective.forEach(array::add);
		if (GuiMonkeyInvariants.STATE_IDS.contains(violation.id())) array.add(MAPPER.createObjectNode().put("invariant", violation.id()));
		if (array.isEmpty()) array.add(MAPPER.createObjectNode().put("snapshot", "empty"));
		return root;
	}

	private static void record(Map<String, Object> entry, long startedNanos) throws IOException {
		entry.put("seconds", (System.nanoTime() - startedNanos) / 1_000_000_000L);
		if (System.nanoTime() - startedNanos > SEED_TIME.toNanos()) entry.put("overTimeLimit", true);
		synchronized (SUMMARY) {
			SUMMARY.removeIf(old -> old.get("seed").equals(entry.get("seed")));
			SUMMARY.add(entry);
			Files.createDirectories(monkeyDirectory());
			write(monkeyDirectory().resolve("summary.json"), MAPPER.valueToTree(SUMMARY));
		}
	}

	private static void write(Path file, JsonNode json) throws IOException {
		Files.writeString(file, MAPPER.writeValueAsString(json) + "\n", StandardCharsets.UTF_8);
	}

	private static Path monkeyDirectory() {
		String configured = System.getProperty("microproject.gui.artifacts.dir");
		Path base = configured == null || configured.isBlank() ? Path.of("build", "reports", "guiTest-artifacts") : Path.of(configured);
		return base.resolve("monkey");
	}
}
