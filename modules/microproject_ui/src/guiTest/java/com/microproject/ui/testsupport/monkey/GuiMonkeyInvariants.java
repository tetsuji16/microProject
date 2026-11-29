/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.monkey;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.microproject.ui.testsupport.ProjectStateSnapshot;
import com.microproject.ui.testsupport.scenario.GuiScenarioRunner;

/**
 * The conditions that must hold after every random step, and after the last one. Each has a short
 * id. The state conditions can also run as the {@code invariant} step of a scenario, which is how a
 * {@code minimal.json} reproduces them.
 */
public final class GuiMonkeyInvariants {
	public static final String NO_UNCAUGHT = "no-uncaught";
	public static final String NO_SEVERE_LOG = "no-severe-log";
	public static final String NO_EDT_STALL = "no-edt-stall";
	public static final String NO_STUCK_DIALOG = "no-stuck-dialog";
	public static final String SUMMARY_SPAN = "summary-span";
	public static final String FS_ORDER = "fs-order";
	public static final String OUTLINE_SHAPE = "outline-shape";
	public static final String SAVE_RELOAD = "save-reload";
	public static final String UNDO_ALL = "undo-all";
	public static final String RIBBON_HEIGHT = "ribbon-height";

	/** Every invariant id. */
	public static final List<String> IDS = List.of(NO_UNCAUGHT, NO_SEVERE_LOG, NO_EDT_STALL, NO_STUCK_DIALOG,
		SUMMARY_SPAN, FS_ORDER, OUTLINE_SHAPE, RIBBON_HEIGHT, SAVE_RELOAD, UNDO_ALL);
	/** The ids that {@link #checkState} can check on its own. */
	public static final List<String> STATE_IDS = List.of(SUMMARY_SPAN, FS_ORDER, OUTLINE_SHAPE, RIBBON_HEIGHT, SAVE_RELOAD,
		UNDO_ALL);

	private static final int FINISH_TO_START = 1;

	private GuiMonkeyInvariants() {
	}

	/** Checks one state invariant; returns what is wrong, or {@code null} when it holds. */
	public static String checkState(GuiScenarioRunner runner, String id) throws Exception {
		return switch (id) {
			case SUMMARY_SPAN -> summarySpan(tasks(runner));
			case FS_ORDER -> fsOrder(tasks(runner));
			case OUTLINE_SHAPE -> outlineShape(tasks(runner));
			case RIBBON_HEIGHT -> runner.ribbonHeightDifference();
			case SAVE_RELOAD -> saveReload(runner);
			case UNDO_ALL -> undoAll(runner);
			default -> throw new IllegalArgumentException("not a state invariant: " + id);
		};
	}

	/** A project that cannot be saved or read back breaks the invariant just as a changed value does. */
	private static String saveReload(GuiScenarioRunner runner) throws Exception {
		try {
			return runner.saveReloadDifference();
		} catch (java.io.IOException | RuntimeException failure) {
			return "saving and reloading failed: " + failure;
		}
	}

	private static List<Map<String, Object>> tasks(GuiScenarioRunner runner) throws Exception {
		return runner.callOnEdt(() -> ProjectStateSnapshot.tasks(runner.project()));
	}

	/** A summary task starts with its earliest child and ends with its latest child. */
	static String summarySpan(List<Map<String, Object>> tasks) {
		for (int row = 0; row < tasks.size(); row++) {
			Map<String, Object> summary = tasks.get(row);
			if (!Boolean.TRUE.equals(summary.get("summary"))) continue;
			String earliest = null;
			String latest = null;
			// The direct children are the following rows one level deeper, up to the next row at this level or above.
			int level = (Integer) summary.get("outlineLevel");
			for (int next = row + 1; next < tasks.size(); next++) {
				Map<String, Object> child = tasks.get(next);
				int childLevel = (Integer) child.get("outlineLevel");
				if (childLevel <= level) break;
				if (childLevel != level + 1) continue;
				String start = (String) child.get("start");
				String end = (String) child.get("end");
				if (earliest == null || start.compareTo(earliest) < 0) earliest = start;
				if (latest == null || end.compareTo(latest) > 0) latest = end;
			}
			if (earliest == null) continue;
			if (!earliest.equals(summary.get("start")) || !latest.equals(summary.get("end"))) {
				return "summary \"" + summary.get("name") + "\" spans " + summary.get("start") + " to " + summary.get("end")
					+ " but its children span " + earliest + " to " + latest;
			}
		}
		return null;
	}

	/** A finish-to-start link with no lag never lets the later task start before the earlier one ends. */
	static String fsOrder(List<Map<String, Object>> tasks) {
		Map<Object, Map<String, Object>> byId = new HashMap<>();
		for (Map<String, Object> task : tasks) byId.put(task.get("uniqueId"), task);
		for (Map<String, Object> task : tasks) {
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> links = (List<Map<String, Object>>) task.get("predecessors");
			for (Map<String, Object> link : links) {
				if (!Integer.valueOf(FINISH_TO_START).equals(link.get("type"))) continue;
				if (!Long.valueOf(0L).equals(link.get("lagMillis"))) continue;
				Map<String, Object> predecessor = byId.get(link.get("predecessorUniqueId"));
				if (predecessor == null) continue;
				if (((String) task.get("start")).compareTo((String) predecessor.get("end")) < 0) {
					return "\"" + task.get("name") + "\" starts " + task.get("start") + ", before its finish-to-start predecessor \""
						+ predecessor.get("name") + "\" ends " + predecessor.get("end");
				}
			}
		}
		return null;
	}

	/** Outline levels start at 1 and never jump more than one level deeper than the row above. */
	static String outlineShape(List<Map<String, Object>> tasks) {
		int previous = 0;
		for (Map<String, Object> task : tasks) {
			// The snapshot counts from 0; scenarios and this check count from 1.
			int level = (Integer) task.get("outlineLevel") + 1;
			if (level < 1 || level > previous + 1) {
				return "\"" + task.get("name") + "\" has outline level " + level + " after a row at level " + previous;
			}
			previous = level;
		}
		return null;
	}

	/** Pressing Ctrl+Z until nothing is left to undo returns the tasks to how they started. */
	private static String undoAll(GuiScenarioRunner runner) throws Exception {
		int limit = runner.undoLimit();
		int presses = 0;
		while (presses < limit && runner.callOnEdt(() -> runner.project().getUndoController().canUndo())) {
			runner.pressKey("ctrl Z");
			presses++;
		}
		List<Map<String, Object>> now = tasks(runner);
		List<Map<String, Object>> before = runner.initialTasks();
		if (now.equals(before)) return null;
		for (int index = 0; index < Math.max(now.size(), before.size()); index++) {
			Object left = index < before.size() ? before.get(index) : null;
			Object right = index < now.size() ? now.get(index) : null;
			if (!java.util.Objects.equals(left, right)) {
				return "after " + presses + " undo presses task " + (index + 1) + " is " + right + " but started as " + left;
			}
		}
		return "states differ after " + presses + " undo presses";
	}
}
