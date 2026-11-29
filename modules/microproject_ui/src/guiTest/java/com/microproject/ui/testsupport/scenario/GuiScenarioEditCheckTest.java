/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.scenario;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.microproject.ui.view.spreadsheet.SpreadSheet;

/** The {@code edit} step checks that its click reaches the table and that F2 opens the intended cell (#1579). */
class GuiScenarioEditCheckTest {
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String FIXTURE = "{\"tasks\": [{\"name\": \"A\"}, {\"name\": \"B\"}, {\"name\": \"C\"}]}";

	@BeforeEach
	void needsDesktop() {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
	}

	private static GuiScenario scenario(String steps) {
		return GuiScenario.parse("{\"name\": \"edit-check\", \"fixture\": " + FIXTURE + ", \"steps\": [" + steps + "]}");
	}

	private static Path refusedScenario(String name) {
		try {
			return Path.of(GuiScenarioEditCheckTest.class.getClassLoader().getResource("scenarios-refused/" + name).toURI());
		} catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}

	@Test
	void strictEditUnderBackstageFailsNamingTheCoveringComponent() throws Exception {
		GuiScenarioFailure failure = assertThrows(GuiScenarioFailure.class,
			() -> GuiScenarioRunner.run(GuiScenario.load(refusedScenario("edit-under-backstage.json"))));
		assertTrue(failure.getMessage().contains("the table is covered"), failure.getMessage());
		assertTrue(failure.getMessage().contains(" named "), failure.getMessage());
	}

	@Test
	void lenientEditUnderBackstageIsRefused() throws Exception {
		GuiScenarioRunner runner = GuiScenarioRunner.open(scenario("{\"snapshot\": \"start\"}"), true);
		try {
			assertNull(runner.step(1, MAPPER.readTree("{\"tab\": \"FileRibbonTask\"}")).refusal());
			GuiScenarioRunner.StepResult result = runner.step(2,
				MAPPER.readTree("{\"edit\": {\"task\": \"B\", \"field\": \"Field.name\", \"text\": \"X\"}}"));
			assertNotNull(result.refusal());
			assertTrue(result.refusal().contains("the table is covered"), result.refusal());
		} finally {
			runner.close();
		}
	}

	@Test
	void editOfAnotherCellIsCancelledAndNamesBothCells() throws Exception {
		GuiScenarioRunner runner = GuiScenarioRunner.open(scenario("{\"snapshot\": \"start\"}"), true);
		try {
			SpreadSheet sheet = runner.callOnEdt(runner::activeSheet);
			// After the table has handled the click, move the selection to row 3, so F2 opens that cell.
			MouseAdapter redirect = new MouseAdapter() {
				@Override public void mouseReleased(MouseEvent event) {
					javax.swing.SwingUtilities.invokeLater(() -> sheet.changeSelection(2, 1, false, false));
				}
			};
			runner.callOnEdt(() -> {
				sheet.addMouseListener(redirect);
				return null;
			});
			GuiScenarioRunner.StepResult result = runner.step(1,
				MAPPER.readTree("{\"edit\": {\"task\": \"A\", \"field\": \"Field.name\", \"text\": \"X\"}}"));
			assertNotNull(result.refusal());
			assertTrue(result.refusal().contains("row 1"), result.refusal());
			assertTrue(result.refusal().contains("on row 3"), result.refusal());
			assertTrue(result.refusal().contains("cancelled"), result.refusal());
			assertFalse(runner.callOnEdt(sheet::isEditing));
			runner.callOnEdt(() -> {
				sheet.removeMouseListener(redirect);
				return null;
			});
		} finally {
			runner.close();
		}
	}

	@Test
	void ordinaryEditStillPasses() throws Exception {
		GuiScenarioRunner.run(scenario("{\"edit\": {\"task\": \"B\", \"field\": \"Field.name\", \"text\": \"Renamed\"}},"
			+ "{\"expect\": {\"task#2.name\": \"Renamed\"}}"));
	}
}
