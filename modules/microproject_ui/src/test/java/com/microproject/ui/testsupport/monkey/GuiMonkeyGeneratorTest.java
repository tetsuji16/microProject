/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class GuiMonkeyGeneratorTest {
	private static final String MENU = "/com/microproject/ui/menu/menuInternal.properties";

	private static Properties menu() throws IOException {
		Properties properties = new Properties();
		try (InputStream in = GuiMonkeyGeneratorTest.class.getResourceAsStream(MENU)) {
			assertTrue(in != null, "menuInternal.properties is on the classpath");
			properties.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
		}
		return properties;
	}

	private static List<GuiMonkeyGenerator.Command> commands() throws IOException {
		try (Reader reader = Files.newBufferedReader(Path.of("src/guiTest/resources/monkey/commands.json"), StandardCharsets.UTF_8)) {
			return GuiMonkeyGenerator.loadCommands(reader, menu());
		}
	}

	@Test
	void sameSeedGivesSameSteps() throws IOException {
		List<JsonNode> first = GuiMonkeyGenerator.generate(42L, 40, commands());
		List<JsonNode> second = GuiMonkeyGenerator.generate(42L, 40, commands());
		assertEquals(40, first.size());
		assertEquals(first, second);
		assertEquals("select", first.get(0).propertyNames().iterator().next(), "a run starts with a selection");
	}

	@Test
	void differentSeedsGiveDifferentSteps() throws IOException {
		assertNotEquals(GuiMonkeyGenerator.generate(1L, 30, commands()), GuiMonkeyGenerator.generate(2L, 30, commands()));
	}

	@Test
	void stepsUseOnlyKnownKindsAndCommands() throws IOException {
		List<String> ids = commands().stream().map(GuiMonkeyGenerator.Command::id).toList();
		for (JsonNode step : GuiMonkeyGenerator.generate(7L, 300, commands())) {
			String kind = step.propertyNames().iterator().next();
			assertTrue(List.of("select", "command", "key", "edit", "scrollGantt").contains(kind), kind);
			if (kind.equals("command")) assertTrue(ids.contains(step.get(kind).asText()), step.toString());
			if (kind.equals("edit") && step.get(kind).get("field").asText().equals("Field.duration")) {
				int days = Integer.parseInt(step.get(kind).get("text").asText().replace("d", ""));
				assertTrue(days >= 1 && days <= 10, step.toString());
			}
		}
	}

	@Test
	void unknownCommandFailsBeforeGeneration() throws IOException {
		String json = "{\"commands\": [{\"id\": \"RibbonIndent\"}, {\"id\": \"RibbonNoSuchCommand\"}]}";
		IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
			() -> GuiMonkeyGenerator.loadCommands(new StringReader(json), menu()));
		assertTrue(failure.getMessage().contains("RibbonNoSuchCommand"), failure.getMessage());
		assertFalse(failure.getMessage().contains("[RibbonIndent"), failure.getMessage());
	}

	@Test
	void checkedInCommandListNamesOnlyDefinedCommands() throws IOException {
		assertFalse(commands().isEmpty());
	}
}
