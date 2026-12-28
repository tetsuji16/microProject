/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.scenario;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.ActionListener;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/** Covers command lookup for monkey runs, whose allowlist contains no File commands. */
class GuiScenarioRibbonLookupTest {
	private static final ObjectMapper MAPPER = new ObjectMapper();

	@BeforeEach
	void needsDesktop() {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
	}

	@Test
	void monkeyLookupNeverSelectsFileTabWhileGenericLookupStillDoes() throws Exception {
		GuiScenario seed = GuiScenario.load(Path.of(getClass().getClassLoader()
			.getResource("scenarios-regression/monkey-seed-1-ribbon-backstage.json").toURI()));
		GuiScenario prefix = new GuiScenario(seed.name(), seed.description(), seed.fixture(), seed.steps().subList(0, 23));

		int genericFileTabClicks = runPrefixAndCountFileTabClicks(prefix, true);
		int monkeyFileTabClicks = runPrefixAndCountFileTabClicks(prefix, false);
		assertTrue(genericFileTabClicks > 0, "the legacy generic resolver should still visit the File tab");
		assertEquals(0, monkeyFileTabClicks, "monkey commands must not visit File or open Backstage");
	}

	private static int runPrefixAndCountFileTabClicks(GuiScenario scenario, boolean searchFileTab) throws Exception {
		GuiScenarioRunner runner = GuiScenarioRunner.open(scenario, true, searchFileTab);
		AtomicInteger fileTabClicks = new AtomicInteger();
		AbstractButton fileTab = findFileTab();
		ActionListener listener = event -> fileTabClicks.incrementAndGet();
		SwingUtilities.invokeAndWait(() -> fileTab.addActionListener(listener));
		try {
			for (int index = 0; index < scenario.steps().size(); index++) runner.step(index + 1, scenario.steps().get(index));
			return fileTabClicks.get();
		} finally {
			SwingUtilities.invokeAndWait(() -> fileTab.removeActionListener(listener));
			runner.close();
		}
	}

	private static AbstractButton findFileTab() throws Exception {
		AbstractButton[] result = new AbstractButton[1];
		SwingUtilities.invokeAndWait(() -> {
			for (Window window : Window.getWindows()) {
				if (!window.isShowing()) continue;
				AbstractButton found = findButton(window, "microProjectRibbonTab-FileRibbonTask");
				if (found != null) {
					result[0] = found;
					return;
				}
			}
		});
		assertNotNull(result[0], "File ribbon tab must be present");
		return result[0];
	}

	private static AbstractButton findButton(Component component, String name) {
		if (component instanceof AbstractButton button && button.isShowing() && name.equals(button.getName())) return button;
		if (component instanceof java.awt.Container container) {
			for (Component child : container.getComponents()) {
				AbstractButton result = findButton(child, name);
				if (result != null) return result;
			}
		}
		return null;
	}

	@Test
	void genericScenarioLookupStillFindsFileCommands() throws Exception {
		GuiScenario scenario = GuiScenario.parse("{\"name\": \"file-ribbon-lookup\", \"fixture\": {\"tasks\": [{\"name\": \"A\"}]}, \"steps\": [{\"command\": \"RibbonSaveProject\"}]}");
		GuiScenarioRunner runner = GuiScenarioRunner.open(scenario, true);
		try {
			GuiScenarioRunner.StepResult save = runner.step(1, MAPPER.readTree("{\"command\": \"RibbonSaveProject\"}"));
			assertNull(save.refusal(), save.refusal());
			assertNotNull(save.dialog(), "Save Project should open its file chooser through the generic resolver");
		} finally {
			runner.close();
		}
	}
}
