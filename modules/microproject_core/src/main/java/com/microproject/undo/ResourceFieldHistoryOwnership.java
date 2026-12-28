/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.undo;

import java.util.List;
import javax.swing.undo.UndoableEdit;
import com.microproject.model.resource.ResourcePool;

/**
 * Value-independent owner check: unlike a value preflight, the identities do
 * not depend on the order of the scalar edits in a history compound.
 */
interface ResourceFieldHistoryOwnership {
	boolean hasResourceFieldHistory();
	boolean permitsResourceFieldReplay();
	boolean whollyDetachedFrom(ResourcePool previous);
	/** Retiring an applied step removes its history, not its already-applied value. */
	void markRetiredWhileApplied();
	boolean retiredWhileApplied();

	static boolean retiredApplied(UndoableEdit edit) {
		return edit instanceof ResourceFieldHistoryOwnership owner && owner.retiredWhileApplied();
	}

	static boolean has(UndoableEdit edit) {
		return edit instanceof ResourceFieldHistoryOwnership owner && owner.hasResourceFieldHistory();
	}

	static boolean permits(UndoableEdit edit) {
		return !(edit instanceof ResourceFieldHistoryOwnership owner) || owner.permitsResourceFieldReplay();
	}

	static boolean whollyDetached(UndoableEdit edit, ResourcePool previous) {
		return edit instanceof ResourceFieldHistoryOwnership owner && owner.whollyDetachedFrom(previous);
	}

	static boolean hasAny(List<? extends UndoableEdit> edits) {
		return edits.stream().anyMatch(ResourceFieldHistoryOwnership::has);
	}

	static boolean permitsAll(List<? extends UndoableEdit> edits) {
		return edits.stream().allMatch(ResourceFieldHistoryOwnership::permits);
	}

	static boolean whollyDetached(List<? extends UndoableEdit> edits, ResourcePool previous) {
		return !edits.isEmpty() && edits.stream().allMatch(edit -> whollyDetached(edit, previous));
	}
}
