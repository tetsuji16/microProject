// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.model.dependency;

import java.util.function.BooleanSupplier;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.association.InvalidAssociationException;
import com.microproject.collaboration.CollaborationLockUnavailableException;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.EditSupport;

/** A prepared history step. Only the cursor receipt is replayed by Swing;
 * any refusal or graph write is handled before that point. */
public final class TaskCellCommand extends AbstractUndoableEdit implements EditSupport.ReplayPreflight {
	private static final long serialVersionUID = 1L;
	public enum Result { CHANGED, STALE, LOCKED }

	private final TaskCellLinkPlan plan;
	private final Field field;
	private final FieldContext context;
	private final DataFactoryUndoController history;
	private boolean acknowledging;

	public TaskCellCommand(TaskCellLinkPlan plan, Field field, FieldContext context) {
		this.plan = plan;
		this.field = field;
		this.context = context;
		if (!plan.matchesField(field)) throw new IllegalArgumentException("Dependency field does not match plan");
		history = plan.project().getUndoController();
	}

	@Override public String getPresentationName() { return field.getName(); }

	// An ordinary compound or unrelated Swing replay must not consume this step.
	@Override public boolean permitsReplay(boolean undo) { return false; }

	@Override public void undo() {
		if (!acknowledging) throw new CannotUndoException();
		super.undo();
	}

	@Override public void redo() {
		if (!acknowledging) throw new CannotRedoException();
		super.redo();
	}

	public Result commit(BooleanSupplier cellCurrent) {
		return execute(false,true,cellCurrent,() -> history.getEditSupport().postEdit(this));
	}

	public void replay(DataFactoryUndoController.CellStep step) {
		execute(step.undoing(),false,() -> step.current(history,this),() -> {
			acknowledging = true;
			try { step.advance(); } finally { acknowledging = false; }
		});
	}

	private boolean ready(boolean undo, boolean initial, BooleanSupplier current) {
		return history != null && history == plan.project().getUndoController()
			&& history.getDataFactory() == plan.project() && !plan.changedTasks().isEmpty()
			&& current.getAsBoolean() && !field.isReadOnly(plan.row(),context)
			&& !FieldContext.isParseOnly(context) && plan.valid(undo,initial);
	}

	private Result execute(boolean undo, boolean initial, BooleanSupplier current, Runnable receipt) {
		if (history == null || !history.getEditSupport().mayStartGuardedCommand() || Thread.holdsLock(history) || ProjectMutationState.isCoordinatorHeldByCurrentThread()
				|| !ProjectMutationState.coordinated(() -> ready(undo,initial,current))) return Result.STALE;
		var session = plan.session();
		boolean[] committed = { false };
		java.util.function.Supplier<Result> apply = () -> plan.project().runAtomicModelCommand(mark -> {
			synchronized (history) {
				if (!ready(undo,initial,current)) return Result.STALE;
				try {
					DependencyService.getInstance().changeCellLinks(plan,undo,this,() -> {
						if (context == null || !context.isNoDirty()) plan.row().setDirty(true);
						field.fireEvent(plan.row(),this,context);
						receipt.run();
					});
				} catch (InvalidAssociationException refused) {
					throw new IllegalStateException("Validated dependency was refused", refused);
				}
				mark.run();
				committed[0] = true;
				return Result.CHANGED;
			}
		}, result -> result == Result.CHANGED, result -> result);
		if (session == null) return apply.get();
		try {
			return session.runWithTaskEditLocks(plan.changedTasks(),apply,task -> committed[0]);
		} catch (CollaborationSession.TaskEditLockedException | CollaborationLockUnavailableException denied) {
			if (committed[0]) throw denied;
			return Result.LOCKED;
		}
	}
}
