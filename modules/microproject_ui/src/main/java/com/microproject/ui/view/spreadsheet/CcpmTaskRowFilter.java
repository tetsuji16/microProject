/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import java.util.Objects;
import java.util.function.Predicate;

import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.schedule.ccpm.CriticalChainManagementSnapshot;

/** Builds the CCPM-only predicate while leaving the view's saved filters untouched. */
final class CcpmTaskRowFilter {
	private CcpmTaskRowFilter() { }

	static Predicate<Node> forMode(CcpmTaskFilterMode mode, CriticalChainManagementSnapshot snapshot) {
		Objects.requireNonNull(mode, "mode");
		if (mode == CcpmTaskFilterMode.ALL) return null;
		Objects.requireNonNull(snapshot, "snapshot");
		return node -> {
			if (node == null || !(node.getImpl() instanceof Task task)) return false;
			var row = snapshot.row(task.getUniqueId());
			return row != null && matches(mode, row.criticalChain(), row.actionable(),
				row.resourceConflict(), row.unfinished());
		};
	}

	static boolean matches(CcpmTaskFilterMode mode, boolean criticalChain, boolean actionable,
		boolean conflict, boolean unfinished) {
		return switch (Objects.requireNonNull(mode, "mode")) {
			case ALL -> true;
			case CRITICAL_CHAIN -> criticalChain;
			case ACTIONABLE -> actionable;
			case CONFLICTS -> conflict;
			case UNFINISHED -> unfinished;
		};
	}
}
