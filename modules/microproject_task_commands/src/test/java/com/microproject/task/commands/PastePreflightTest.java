// MIT License
// Copyright (c) 2026 microProject
package com.microproject.task.commands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.task.commands.PastePreflight.Root;
import com.microproject.task.commands.PastePreflight.Row;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult.Status;

class PastePreflightTest {
	@Test void refusalOrder() {
		var root = new Root(0, true);
		var duplicate = List.of(root, root);
		var rows = List.of(Row.INVISIBLE, Row.VOID);
		assertEquals(new TaskCommandResult(Status.REJECTED, "document-read-only"),
			PastePreflight.refusal(true, 1, 2, duplicate, rows).orElseThrow());
		assertEquals(new TaskCommandResult(Status.STALE_PROJECTION, "projection-revision-changed"),
			PastePreflight.refusal(false, 1, 2, duplicate, rows).orElseThrow());
		for (var invalid : List.of(duplicate, List.of(new Root(1, false))))
			assertEquals(new TaskCommandResult(Status.INVALID_INTENT, "invalid-task-paste-batch"),
				PastePreflight.refusal(false, 1, 1, invalid, rows).orElseThrow());
		var valid = List.of(root, new Root(1, true));
		assertEquals(new TaskCommandResult(Status.MISSING_TASK, "paste-anchor-not-visible"),
			PastePreflight.refusal(false, 1, 1, valid, rows).orElseThrow());
		for (var row : List.of(Row.MISSING, Row.VOID))
			assertEquals(new TaskCommandResult(Status.MISSING_TASK, "paste-anchor-not-editable"),
				PastePreflight.refusal(false, 1, 1, valid, List.of(row, Row.INVISIBLE)).orElseThrow());
		assertTrue(PastePreflight.refusal(false, 1, 1, valid, List.of(Row.SYNTHETIC_VOID, Row.PRESENT)).isEmpty());
	}
}
