/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

import java.io.IOException;
import java.io.Reader;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.SplittableRandom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Builds a list of GUI scenario steps from a seed. The same seed and step count always give the
 * same list: only {@link SplittableRandom} is used, and nothing depends on time or hash order.
 * The generator knows nothing about the application state; a step that does not fit the state is
 * refused when it runs.
 */
public final class GuiMonkeyGenerator {
	/** The table rows the generator selects from; the fixture starts with eight. */
	static final int ROWS = 6;
	private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
	private static final ObjectMapper MAPPER = new ObjectMapper();
	/** The first day of the default fixture; Gantt scroll targets are offsets from it. */
	private static final LocalDate FIRST_DAY = LocalDate.of(2026, 1, 5);

	/** One command that the generator may use, with its relative weight. */
	public record Command(String id, int weight) {
	}

	private GuiMonkeyGenerator() {
	}

	/**
	 * Reads {@code commands.json} ({@code {"commands": [{"id": "...", "weight": 1}]}}) and checks every
	 * id against {@code menuProperties} (the {@code <id>.action} keys of {@code menuInternal.properties}).
	 * An unknown id fails here, before any step is generated.
	 */
	public static List<Command> loadCommands(Reader json, Properties menuProperties) throws IOException {
		JsonNode root = MAPPER.readTree(json);
		List<Command> commands = new ArrayList<>();
		List<String> unknown = new ArrayList<>();
		for (JsonNode entry : root.path("commands")) {
			String id = entry.isTextual() ? entry.asText() : entry.path("id").asText("");
			int weight = entry.isObject() ? entry.path("weight").asInt(1) : 1;
			if (id.isBlank() || weight < 1) throw new IllegalArgumentException("bad command entry: " + entry);
			if (menuProperties.getProperty(id + ".action") == null) unknown.add(id);
			commands.add(new Command(id, weight));
		}
		if (!unknown.isEmpty()) {
			throw new IllegalArgumentException("commands.json names commands that menuInternal.properties does not define: " + unknown);
		}
		if (commands.isEmpty()) throw new IllegalArgumentException("commands.json lists no commands");
		return List.copyOf(commands);
	}

	/** {@code count} steps (at least 1) for {@code seed}, drawing commands from {@code commands}. */
	public static List<JsonNode> generate(long seed, int count, List<Command> commands) {
		if (count < 1) throw new IllegalArgumentException("a run needs at least one step: " + count);
		if (commands.isEmpty()) throw new IllegalArgumentException("no commands to choose from");
		int totalWeight = commands.stream().mapToInt(Command::weight).sum();
		SplittableRandom random = new SplittableRandom(seed);
		List<JsonNode> steps = new ArrayList<>();
		for (int index = 0; index < count; index++) {
			// Start with a selection so the first command has something to act on.
			int roll = index == 0 ? 0 : random.nextInt(100);
			if (roll < 20) steps.add(select(random));
			else if (roll < 65) steps.add(command(random, commands, totalWeight));
			else if (roll < 75) steps.add(key(random));
			else if (roll < 90) steps.add(edit(random));
			else steps.add(scroll(random));
		}
		return steps;
	}

	private static JsonNode select(SplittableRandom random) {
		int rows = random.nextInt(10) < 7 ? 1 : 2 + random.nextInt(2);
		List<Integer> chosen = new ArrayList<>();
		while (chosen.size() < rows) {
			int row = 1 + random.nextInt(ROWS);
			if (!chosen.contains(row)) chosen.add(row);
		}
		ObjectNode body = NODES.objectNode();
		var array = body.putArray("rows");
		chosen.forEach(array::add);
		return NODES.objectNode().set("select", body);
	}

	private static JsonNode command(SplittableRandom random, List<Command> commands, int totalWeight) {
		int pick = random.nextInt(totalWeight);
		for (Command command : commands) {
			pick -= command.weight();
			if (pick < 0) return NODES.objectNode().put("command", command.id());
		}
		throw new IllegalStateException("unreachable");
	}

	private static JsonNode key(SplittableRandom random) {
		return NODES.objectNode().put("key", random.nextInt(10) < 6 ? "ctrl Z" : "ctrl Y");
	}

	private static JsonNode edit(SplittableRandom random) {
		ObjectNode body = NODES.objectNode();
		body.put("row", 1 + random.nextInt(ROWS));
		if (random.nextInt(10) < 6) {
			body.put("field", "Field.duration");
			body.put("text", (1 + random.nextInt(10)) + "d");
		} else {
			body.put("field", "Field.name");
			body.put("text", "Task " + (1 + random.nextInt(99)));
		}
		return NODES.objectNode().set("edit", body);
	}

	private static JsonNode scroll(SplittableRandom random) {
		ObjectNode body = NODES.objectNode();
		body.put("date", FIRST_DAY.plusDays(random.nextInt(60)).toString());
		return NODES.objectNode().set("scrollGantt", body);
	}
}
