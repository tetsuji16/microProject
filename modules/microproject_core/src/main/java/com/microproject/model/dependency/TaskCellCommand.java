// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.model.dependency;

import java.util.function.BooleanSupplier;
import java.util.List;
import com.microproject.model.task.Task;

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
public final class TaskCellCommand extends AbstractUndoableEdit implements EditSupport.PreparedReplay {
	private static final long serialVersionUID = 1L;
	public enum Result { CHANGED, STALE, LOCKED }

	private final TaskCellLinkPlan plan;
	private final Field field;
	private final FieldContext context;
	private final DataFactoryUndoController history;
	private DataFactoryUndoController.CellStep acknowledging;
	private record Paste(TaskCellLinkPlan links, String before, String after, Field nameField) {
		boolean renamed() { return nameField != null && !java.util.Objects.equals(before, after); }
	}
	private final List<Paste> paste;
	private final List<TaskCellLinkPlan> plans;
	private boolean pasteCommitted;
	boolean isPaste() { return paste != null; }

	public static boolean acceptsLocalPaste(com.microproject.model.task.Project project) {
		if (!project.isLocal() || project.isOpenedAsSubproject() || project.isResourcePoolProject()
				|| project.getCollaborationSession() != null
				|| (project.getSharedResourcePoolFile() != null && !project.getSharedResourcePoolFile().isBlank())) return false;
		for (var task : project.getTaskList()) {
			if (!(task instanceof com.microproject.model.task.NormalTask) || task.isExternal() || task.isInSubproject()
					|| task.isSubproject() || task.getProject() != project || task.getOwningProject() != project) return false;
			for (var edge : task.getPredecessorList()) if (!(edge instanceof Dependency dependency)
					|| dependency.isCrossProject() || !(dependency.getPredecessor() instanceof com.microproject.model.task.Task from)
					|| from.getOwningProject() != project) return false;
			for (var edge : task.getSuccessorList()) if (!(edge instanceof Dependency dependency)
					|| dependency.isCrossProject() || !(dependency.getSuccessor() instanceof com.microproject.model.task.Task to)
					|| to.getOwningProject() != project) return false;
		}
		return true;
	}

	public record Input(Task row, Field links, String input, String name) { }

	/** Reject a jointly invalid same-direction link plan before a heterogeneous paste writes any cell. */
	public static boolean canPasteLinkPlan(List<Input> rows) {
		if (rows.isEmpty()) return true;
		return ProjectMutationState.coordinated(() -> {
			var project = rows.getFirst().row().getProject();
			var plans = new java.util.ArrayList<TaskCellLinkPlan>();
			try {
				for (var input : rows) {
					if (input.row().getProject() != project) return false;
					plans.add(TaskCellLinkPlan.capture(input.row(), "Field.predecessors".equals(input.links().getId()))
						.parse(input.input(),true));
				}
				return TaskCellLinkPlan.safeLegacyOrder(plans);
			} catch (com.microproject.field.FieldParseException denied) { return false; }
		});
	}

	public static boolean paste(List<Input> rows, BooleanSupplier current) {
		if (rows.isEmpty() || ProjectMutationState.isCoordinatorHeldByCurrentThread()) return false;
		var command = ProjectMutationState.coordinated(() -> {
			try {
				var field = rows.getFirst().links();
				var items = new java.util.ArrayList<Paste>();
				var seen = new java.util.IdentityHashMap<Task,Boolean>();
				for (var input : rows) {
					var task = input.row();
					if (field != input.links() || seen.put(task, true) != null
							|| task.getProject() != rows.getFirst().row().getProject()) return null;
					var plan = TaskCellLinkPlan.capture(task, "Field.predecessors".equals(field.getId())).parse(input.input(),true);
					var nameField = input.name() == null ? null : com.microproject.configuration.Configuration.getFieldFromId("Field.name");
					items.add(new Paste(plan, task.getName(), input.name(), nameField));
				}
				return new TaskCellCommand(items.getFirst().links(), field, null, List.copyOf(items));
			} catch (com.microproject.field.FieldParseException denied) { return null; }
		});
		if (command == null) return false;
		try { return command.commit(current) == Result.CHANGED; }
		catch (RuntimeException failure) {
			if (!command.pasteCommitted) throw failure;
			java.util.logging.Logger.getLogger(TaskCellCommand.class.getName()).log(
				java.util.logging.Level.WARNING, "Observer failed after paste commit", failure);
			return true;
		}
	}

	public TaskCellCommand(TaskCellLinkPlan plan, Field field, FieldContext context) {
		this(plan, field, context, null);
	}

	private TaskCellCommand(TaskCellLinkPlan plan, Field field, FieldContext context, List<Paste> paste) {
		this.paste = paste;
		plans = paste == null ? List.of(plan) : paste.stream().map(Paste::links).toList();
		this.plan = plan;
		this.field = field;
		this.context = context;
		if (!plan.matchesField(field)) throw new IllegalArgumentException("Dependency field does not match plan");
		history = plan.project().getUndoController();
	}

	@Override public String getPresentationName() { return field.getName(); }

	@Override public void undo() {
		if (acknowledging == null || !acknowledging.undoing()) throw new CannotUndoException();
		super.undo();
	}

	@Override public void redo() {
		if (acknowledging == null || acknowledging.undoing()) throw new CannotRedoException();
		super.redo();
	}

	public Result commit(BooleanSupplier cellCurrent) {
		return execute(false,true,cellCurrent,() -> history.getEditSupport().postEdit(this));
	}

	@Override public void replay(DataFactoryUndoController.CellStep step) {
		execute(step.undoing(),false,() -> step.current(history,this),() -> {
			acknowledge(step);
		});
	}

	private void acknowledge(DataFactoryUndoController.CellStep step) {
		if (acknowledging != null) throw new IllegalStateException("Nested dependency history receipt");
		acknowledging = step;
		try { step.advance(); }
		finally { clearAcknowledgement(); }
	}

	private void clearAcknowledgement() { acknowledging = null; }

	private boolean ready(boolean undo, boolean initial, BooleanSupplier current) {
		if (history == null || history != plan.project().getUndoController()
				|| history.getDataFactory() != plan.project() || !current.getAsBoolean()
				|| FieldContext.isParseOnly(context)) return false;
		if (paste == null) return !plan.changedTasks().isEmpty() && !field.isReadOnly(plan.row(),context)
			&& plan.valid(undo,initial);
		if (!acceptsLocalPaste(plan.project()) || plan.project().isReadOnly()) return false;
		boolean changed = false;
		for (var item : paste) {
			var links = item.links();
			var row = links.row();
			if (field.isReadOnly(row,context) || !links.valid(undo,initial,true)) return false;
			if (item.nameField() != null && (item.nameField().isReadOnly(row,null)
					|| !java.util.Objects.equals(row.getName(), undo ? item.after() : item.before()))) return false;
			changed |= item.renamed() || !links.changedTasks().isEmpty();
		}
		return changed && TaskCellLinkPlan.finalGraphValid(plans,undo);
	}

	private Result execute(boolean undo, boolean initial, BooleanSupplier current, Runnable receipt) {
		if (history == null || !history.getEditSupport().mayStartGuardedCommand() || Thread.holdsLock(history) || ProjectMutationState.isCoordinatorHeldByCurrentThread()
				|| !ProjectMutationState.coordinated(() -> ready(undo,initial,current))) return Result.STALE;
		var session = plan.session();
		boolean[] committed = { false };
		java.util.function.Supplier<Result> apply = () -> plan.project().runAtomicModelCommand(mark -> {
			synchronized (history) {
				if (!ready(undo,initial,current)) return Result.STALE;
				if (paste == null) applyLinks(undo,receipt,() -> {});
				else {
					if (!(plan.project().getSchedulingAlgorithm() instanceof com.microproject.schedule.criticalpath.CriticalPath cp)
							|| !cp.tryAtomicLinkEdit(reconcile -> applyLinks(undo, receipt, reconcile))) return Result.STALE;
					pasteCommitted = true;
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

	private void applyLinks(boolean undo, Runnable receipt, Runnable reconcile) {
		var restores = new java.util.ArrayList<Runnable>();
		if (paste != null) for (var item : paste) if (item.renamed())
			restores.add(item.links().row().captureNameRollback());
		Runnable restore = () -> restores.forEach(Runnable::run);
		try {
			DependencyService.getInstance().changeCellLinks(plans,undo,this,() -> {
				if (paste != null) for (var item : paste) if (item.renamed()) {
					var row = item.links().row();
					row.setName(undo ? item.before() : item.after());
					row.setDirty(true);
					item.nameField().fireEvent(row,this,null);
				}
				for (var links : plans) {
					if (!links.changedTasks().isEmpty() && (context == null || !context.isNoDirty()))
						links.row().setDirty(true);
					if (!links.changedTasks().isEmpty()) field.fireEvent(links.row(),this,context);
				}
				reconcile.run();
				if (paste != null) for (var item : paste)
					if (!item.links().valid(!undo,false,true) || item.nameField() != null
							&& !java.util.Objects.equals(item.links().row().getName(), undo ? item.before() : item.after()))
						throw new IllegalStateException("Paste result changed");
				receipt.run();
			});
		} catch (InvalidAssociationException refused) {
			restore.run();
			throw new IllegalStateException("Validated dependency was refused", refused);
		} catch (RuntimeException | Error failure) {
			restore.run();
			throw failure;
		}
	}
}
