// MIT License
// Copyright (c) 2026 microProject
package com.microproject.task.commands;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult.Status;

/** Evaluates a single snapshot without acquiring locks or resolving live nodes. */
public final class PastePreflight {
	private PastePreflight() {}

	public record Root(int identity, boolean taskOrVoid) {}
	public enum Row { INVISIBLE, MISSING, VOID, SYNTHETIC_VOID, PRESENT }

	public static Optional<TaskCommandResult> refusal(boolean readOnly, long expected, long current,
			List<Root> roots, List<Row> rows) {
		if (readOnly)
			return reject(Status.REJECTED, "document-read-only");
		if (current != expected)
			return reject(Status.STALE_PROJECTION, "projection-revision-changed");
		var identities = new HashSet<Integer>();
		for (Root root : roots) {
			if (!identities.add(root.identity()) || !root.taskOrVoid())
				return reject(Status.INVALID_INTENT, "invalid-task-paste-batch");
		}
		for (Row row : rows) {
			if (row == Row.INVISIBLE)
				return reject(Status.MISSING_TASK, "paste-anchor-not-visible");
			if (row == Row.MISSING || row == Row.VOID)
				return reject(Status.MISSING_TASK, "paste-anchor-not-editable");
		}
		return Optional.empty();
	}

	private static Optional<TaskCommandResult> reject(Status status, String reason) {
		return Optional.of(new TaskCommandResult(status, reason));
	}
}
