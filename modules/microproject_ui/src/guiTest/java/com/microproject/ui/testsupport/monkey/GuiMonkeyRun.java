/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microproject.ui.testsupport.GuiRunRecorder;
import com.microproject.ui.testsupport.scenario.GuiScenario;
import com.microproject.ui.testsupport.scenario.GuiScenarioRunner;

/**
 * Runs a list of generated steps in a fresh main window and checks the invariants after every
 * step. A step that the application refuses is not a violation. The run stops at the first
 * violation.
 */
final class GuiMonkeyRun {
	/** A stall this long (milliseconds) breaks {@code no-edt-stall}. */
	static final long STALL_LIMIT_MILLIS = 2000L;
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private int refused;
	private int dialogs;

	int refused() {
		return refused;
	}

	int dialogs() {
		return dialogs;
	}

	/**
	 * Runs {@code steps} against a new window. The attempt holds the steps that actually ran (refused
	 * ones left out, closed dialogs added as {@code dialog} steps), which replay as a strict scenario.
	 */
	GuiMonkeyShrinker.Attempt execute(String name, JsonNode fixture, List<JsonNode> steps, boolean snapshotOnViolation)
			throws Exception {
		GuiScenario scenario = new GuiScenario(name, "random GUI run", fixture, steps);
		GuiRunRecorder.Session recorder = GuiRunRecorder.current();
		List<JsonNode> effective = new ArrayList<>();
		GuiScenarioRunner runner = GuiScenarioRunner.open(scenario, true);
		try {
			// Opening the window is not a step: only events after it count.
			int uncaught = recorder.count("uncaught");
			int severe = severeLogs(recorder).size();
			int stalls = recorder.events("edt-stall").size();
			for (int index = 0; index < steps.size(); index++) {
				int number = index + 1;
				JsonNode step = steps.get(index);
				GuiScenarioRunner.StepResult result = runner.step(number, step);
				if (result.refusal() != null) {
					refused++;
				} else {
					effective.add(step);
					if (result.dialog() != null) effective.add(MAPPER.createObjectNode().set("dialog",
						MAPPER.createObjectNode().put("press", "escape")));
				}
				if (result.dialog() != null) dialogs++;
				GuiMonkeyViolation violation = checkAfterStep(runner, recorder, result, number, uncaught, severe, stalls);
				if (violation != null) return violated(runner, violation, effective, snapshotOnViolation);
			}
			for (String id : List.of(GuiMonkeyInvariants.SAVE_RELOAD, GuiMonkeyInvariants.UNDO_ALL)) {
				String problem = GuiMonkeyInvariants.checkState(runner, id);
				if (problem != null) {
					return violated(runner, new GuiMonkeyViolation(id, 0, problem), effective, snapshotOnViolation);
				}
			}
			return new GuiMonkeyShrinker.Attempt(null, effective);
		} finally {
			runner.close();
		}
	}

	private static GuiMonkeyShrinker.Attempt violated(GuiScenarioRunner runner, GuiMonkeyViolation violation,
			List<JsonNode> effective, boolean snapshot) {
		if (snapshot) GuiRunRecorder.snapshot("violation-" + violation.id());
		return new GuiMonkeyShrinker.Attempt(violation, effective);
	}

	private static GuiMonkeyViolation checkAfterStep(GuiScenarioRunner runner, GuiRunRecorder.Session recorder,
			GuiScenarioRunner.StepResult result, int number, int uncaught, int severe, int stalls) throws Exception {
		if (recorder.count("uncaught") > uncaught) {
			return new GuiMonkeyViolation(GuiMonkeyInvariants.NO_UNCAUGHT, number, lastEvent(recorder, "uncaught"));
		}
		if (severeLogs(recorder).size() > severe) {
			return new GuiMonkeyViolation(GuiMonkeyInvariants.NO_SEVERE_LOG, number, lastEvent(recorder, "log-severe"));
		}
		List<Map<String, Object>> stallEvents = recorder.events("edt-stall");
		for (int index = stalls; index < stallEvents.size(); index++) {
			Object duration = stallEvents.get(index).get("durationMillis");
			if (duration instanceof Number millis && millis.longValue() >= STALL_LIMIT_MILLIS) {
				return new GuiMonkeyViolation(GuiMonkeyInvariants.NO_EDT_STALL, number, "the EDT stalled for " + millis + " ms");
			}
		}
		if (result.dialogStuck()) {
			return new GuiMonkeyViolation(GuiMonkeyInvariants.NO_STUCK_DIALOG, number,
				"the dialog \"" + result.dialog() + "\" stayed open after two Escape presses");
		}
		for (String id : List.of(GuiMonkeyInvariants.SUMMARY_SPAN, GuiMonkeyInvariants.FS_ORDER, GuiMonkeyInvariants.OUTLINE_SHAPE,
				GuiMonkeyInvariants.RIBBON_HEIGHT)) {
			String problem = GuiMonkeyInvariants.checkState(runner, id);
			if (problem != null) return new GuiMonkeyViolation(id, number, problem);
		}
		return null;
	}

	private static String lastEvent(GuiRunRecorder.Session recorder, String type) {
		List<Map<String, Object>> events = type.equals("log-severe") ? severeLogs(recorder) : recorder.events(type);
		String text = events.isEmpty() ? type : events.get(events.size() - 1).toString();
		return text.length() > 600 ? text.substring(0, 600) + "..." : text;
	}

	/**
	 * The SEVERE log records that count as a violation. The application reports text it rejects (an
	 * invalid duration, for example) through {@code Alert} at SEVERE level; that is the application
	 * refusing an input, so it is left out.
	 */
	private static List<Map<String, Object>> severeLogs(GuiRunRecorder.Session recorder) {
		List<Map<String, Object>> severe = new ArrayList<>();
		for (Map<String, Object> event : recorder.events("log")) {
			if (java.util.logging.Level.parse(String.valueOf(event.get("levelValue"))).intValue() < java.util.logging.Level.SEVERE.intValue()) continue;
			if ("com.microproject.util.Alert".equals(event.get("logger"))) continue;
			severe.add(event);
		}
		return severe;
	}
}
