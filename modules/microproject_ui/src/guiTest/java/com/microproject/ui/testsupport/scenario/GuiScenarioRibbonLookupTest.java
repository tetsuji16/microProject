/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/** A speculative command lookup must not click File and expose a save path to monkey input. */
class GuiScenarioRibbonLookupTest {
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String FILE_TAB = "microProjectRibbonTab-FileRibbonTask";

	private static void needsDesktop() {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
	}

	private static GuiScenario fixture() {
		return GuiScenario.parse("{\"name\":\"ribbon-lookup\",\"fixture\":{\"tasks\":[{\"name\":\"A\"},{\"name\":\"B\"}]},\"steps\":[{\"snapshot\":\"start\"}]}");
	}

	private static AWTEventListener observeFileClicks(AtomicInteger clicks) {
		return event -> {
			if (event instanceof MouseEvent mouse && mouse.getID() == MouseEvent.MOUSE_PRESSED
					&& mouse.getSource() instanceof Component component && FILE_TAB.equals(component.getName())) {
				clicks.incrementAndGet();
			}
		};
	}

	@Test
	void speculativeTabOrderExcludesOnlyFileInMonkeyMode() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JButton file = new JButton(); file.setName(FILE_TAB);
			JButton task = new JButton(); task.setName("microProjectRibbonTab-TaskRibbonTask");
			JButton view = new JButton(); view.setName("microProjectRibbonTab-ViewRibbonTask");
			JButton context = new JButton(); context.setName("microProjectRibbonTab-GanttFormatRibbonTask");
			List<javax.swing.AbstractButton> tabs = List.of(file, task, view, context);
			assertEquals(List.of(task, view, context), GuiScenarioRunner.discoveryTabs(tabs, true));
			assertEquals(tabs, GuiScenarioRunner.discoveryTabs(tabs, false));
		});
	}

	@Test
	void monkeyLookupFromAnotherTabNeverClicksFile() throws Exception {
		needsDesktop();
		GuiScenarioRunner runner = GuiScenarioRunner.open(fixture(), true);
		AtomicInteger clicks = new AtomicInteger();
		AWTEventListener observer = observeFileClicks(clicks);
		Toolkit.getDefaultToolkit().addAWTEventListener(observer, AWTEvent.MOUSE_EVENT_MASK);
		try {
			assertNull(runner.step(1, MAPPER.readTree("{\"select\":{\"tasks\":[\"B\"]}}")).refusal());
			assertNull(runner.step(2, MAPPER.readTree("{\"tab\":\"ViewRibbonTask\"}")).refusal());
			var result = runner.step(3, MAPPER.readTree("{\"command\":\"RibbonIndent\"}"));
			assertEquals(0, clicks.get(), "Search touched File/Backstage");
			assertNull(result.refusal());
			assertNull(result.dialog());
			assertEquals("A", runner.callOnEdt(() -> runner.project().getTasks().stream()
				.filter(task -> "B".equals(task.getName())).findFirst().orElseThrow().getWbsParentName()));
			assertNull(runner.step(4, MAPPER.readTree("{\"edit\":{\"task\":\"B\",\"field\":\"Field.name\",\"text\":\"Renamed\"}}")).refusal());
			assertNotNull(runner.step(5, MAPPER.readTree("{\"command\":\"NonexistentRibbonCommand\"}")).refusal());
			assertEquals(0, clicks.get(), "Failed search touched File/Backstage");
		} finally {
			Toolkit.getDefaultToolkit().removeAWTEventListener(observer);
			runner.close();
		}
	}

	@Test
	void explicitFileTabStillOpensBackstage() throws Exception {
		needsDesktop();
		GuiScenarioRunner runner = GuiScenarioRunner.open(fixture(), false);
		AtomicInteger clicks = new AtomicInteger();
		AWTEventListener observer = observeFileClicks(clicks);
		Toolkit.getDefaultToolkit().addAWTEventListener(observer, AWTEvent.MOUSE_EVENT_MASK);
		try {
			assertNull(runner.step(1, MAPPER.readTree("{\"tab\":\"FileRibbonTask\"}")).refusal());
			assertEquals(1, clicks.get());
			var blocked = runner.step(2, MAPPER.readTree("{\"edit\":{\"task\":\"B\",\"field\":\"Field.name\",\"text\":\"X\"}}"));
			assertNotNull(blocked.refusal());
			assertTrue(blocked.refusal().contains("the table is covered"), blocked.refusal());
		} finally {
			Toolkit.getDefaultToolkit().removeAWTEventListener(observer);
			runner.close();
		}
	}
}
