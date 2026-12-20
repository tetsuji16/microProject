/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import java.time.Instant;
import java.util.UUID;
import java.util.logging.Logger;

import com.microproject.model.task.Project;
import com.microproject.undo.EditSupport;
import com.microproject.undo.ScheduleEdit;

/** Canonical, undoable command service for excluding accidental CCPM observations. */
public final class CriticalChainBufferHistoryService {
	private static final Logger LOGGER = Logger.getLogger(CriticalChainBufferHistoryService.class.getName());
	public enum Status { CHANGED, REJECTED, FAILED }
	public record Outcome(Status status, String reason, CriticalChainBufferHistory.Point observation) {
		public boolean changed() { return status == Status.CHANGED; }
	}

	/** Persist only an explicitly accepted measurement. Viewing a chart never calls this command. */
	public Outcome record(Project project, CriticalChainBufferHistory.Point point) {
		if (project == null || project.isReadOnly() || point == null)
			return new Outcome(Status.REJECTED, "not-recordable", null);
		var prior = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		var before = BufferHistoryState.capture(prior);
		var history = project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
		history.add(point);
		var after = BufferHistoryState.capture(history);
		if (after.equals(before)) return new Outcome(Status.REJECTED, "unchanged", null);
		var edits = project.getUndoController().getEditSupport();
		if (edits != null) ScheduleEdit.postChange(edits, () -> "Record CCPM observation", () -> {
			if (before == null) project.removeTransientDocumentState(CriticalChainBufferHistory.class);
			else before.restore(project);
			project.setDirty(true);
		}, () -> { after.restore(project); project.setDirty(true); });
		project.setDirty(true);
		return new Outcome(Status.CHANGED, "recorded", point);
	}

	public Outcome retract(Project project, UUID observationId, String reason, String actorId, String actorName) {
		if (project == null) return rejected("no-project", observationId);
		if (project.isReadOnly()) return rejected("read-only", observationId);
		if (observationId == null) return rejected("no-observation", null);
		if (reason == null || reason.isBlank()) return rejected("reason-required", observationId);
		CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		if (history == null) return rejected("history-empty", observationId);
		BufferHistoryState before = BufferHistoryState.capture(history);
		CriticalChainBufferHistory.Point point;
		try {
			point = history.retract(observationId, reason.trim(), actorId, actorName, Instant.now());
		} catch (RuntimeException exception) {
			LOGGER.severe(() -> "UI_COMMAND id=CCPM_BUFFER_OBSERVATION_RETRACT status=failed observationId="
				+ observationId + " error=" + exception.getClass().getSimpleName());
			return new Outcome(Status.FAILED, "mutation-failed", null);
		}
		if (point == null) return rejected("observation-not-found", observationId);
		BufferHistoryState after = BufferHistoryState.capture(history);
		postUndo(project, before, after);
		LOGGER.info(() -> "UI_COMMAND id=CCPM_BUFFER_OBSERVATION_RETRACT status=changed observationId=" + observationId
			+ " modelBefore=active observation modelAfter=retracted undo=posted");
		return new Outcome(Status.CHANGED, "retracted", point);
	}

	private static Outcome rejected(String reason, UUID observationId) {
		LOGGER.warning(() -> "UI_COMMAND id=CCPM_BUFFER_OBSERVATION_RETRACT status=rejected reason=" + reason
			+ " observationId=" + observationId);
		return new Outcome(Status.REJECTED, reason, null);
	}

	private static void postUndo(Project project, BufferHistoryState before, BufferHistoryState after) {
		EditSupport edits = project.getUndoController().getEditSupport();
		if (edits == null) return;
		ScheduleEdit.postChange(edits, () -> "Discard CCPM observation",
			() -> before.restore(project), () -> after.restore(project));
	}
}
