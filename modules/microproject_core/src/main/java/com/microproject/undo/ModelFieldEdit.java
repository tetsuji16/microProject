/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.undo;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;
import javax.swing.undo.UndoableEdit;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.field.Field;
import com.microproject.model.costing.CostRate;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;

/**
 *
 */
public class ModelFieldEdit extends AbstractUndoableEdit implements UndoEditTargets.Targeted, ResourceFieldHistoryOwnership {
	private static final long serialVersionUID = -2232501896415606557L;

	private static final Logger logger = Logger.getLogger(ModelFieldEdit.class.getName());
	protected NodeModel model;
	protected Field field;
	protected Node node;
	protected Object value,oldValue;
	protected FieldContext context;
	protected Object source;
	private final transient CostRate.LegacyRateRepair legacyRateRepair;
	private final transient ResourcePool resourcePoolOwner;
	private final transient ResourceImpl resourceTarget;
	private final transient Assignment assignmentTarget;
	private final transient Project assignmentOwner;
	private final transient ResourcePool assignmentPoolOwner;
	private final transient Resource assignmentResource;
	private transient volatile boolean retiredWhileApplied;

	@Override public void markRetiredWhileApplied() { retiredWhileApplied = true; }
	@Override public boolean retiredWhileApplied() { return retiredWhileApplied; }

	@Override
	public java.util.Collection<?> editTargets() {
		return UndoEditTargets.of(node);
	}
	
	/**
	 * @param model
	 * @param field
	 * @param node
	 * @param value
	 * @param oldValue
	 * @param context
	 */
	public ModelFieldEdit(NodeModel model, Field field,
			Node node, Object source,Object value, Object oldValue,
			FieldContext context) {
		this(model, field, node, source, value, oldValue, context, null);
	}

	private ModelFieldEdit(NodeModel model, Field field, Node node, Object source, Object value,
			Object oldValue, FieldContext context, CostRate.LegacyRateRepair legacyRateRepair) {
		super();
		this.legacyRateRepair = legacyRateRepair;
		this.model = model;
		this.field = field;
		this.node = node;
		this.value = value;
		this.oldValue = oldValue;
		this.context = context;
		this.source=source;
		resourcePoolOwner = model != null && model.getDataFactory() instanceof ResourcePool pool && node != null
			&& node.getImpl() instanceof ResourceImpl ? pool : null;
		resourceTarget = resourcePoolOwner == null ? null : (ResourceImpl) node.getImpl();
		assignmentTarget = model != null && model.getDataFactory() instanceof ResourcePool
			&& node != null && node.getImpl() instanceof Assignment assignment ? assignment : null;
		assignmentOwner = assignmentTarget == null ? null : assignmentTarget.getOwningProject();
		assignmentPoolOwner = assignmentTarget == null ? null : (ResourcePool) model.getDataFactory();
		assignmentResource = assignmentTarget == null ? null : assignmentTarget.getResource();
	}
	/** Only the actual legacy repair participates in guarded history; ordinary field edits are unchanged. */
	public static ModelFieldEdit create(NodeModel model, Field field, Node node, Object source,
			Object value, Object oldValue, FieldContext context, CostRate.LegacyRateRepair repair) {
		return repair == null ? new ModelFieldEdit(model, field, node, source, value, oldValue, context)
			: new LegacyRateFieldEdit(model, field, node, source, value, oldValue, context, repair);
	}

	/**
	 * An entry that changes more than the value of its field. Undo and Redo bring back the states before and after it,
	 * under the same ownership checks as any other field edit.
	 */
	public static ModelFieldEdit withStates(NodeModel model, Field field, Node node, Object source,
			Object value, Object oldValue, FieldContext context, UndoableEdit states) {
		return new StateFieldEdit(model, field, node, source, value, oldValue, context, states);
	}

	private static final class StateFieldEdit extends ModelFieldEdit {
		private static final long serialVersionUID = 1L;
		private final UndoableEdit states;

		private StateFieldEdit(NodeModel model, Field field, Node node, Object source,
				Object value, Object oldValue, FieldContext context, UndoableEdit states) {
			super(model, field, node, source, value, oldValue, context);
			this.states = java.util.Objects.requireNonNull(states);
		}

		@Override protected void replay(boolean undo) {
			if (undo) states.undo();
			else states.redo();
			// The states carry the saved marks of their time, but the document can have been saved since.
			if (node.getImpl() instanceof Assignment assignment) assignment.setDirty(true);
		}
	}

	private static final class LegacyRateFieldEdit extends ModelFieldEdit implements EditSupport.ReplayPreflight {
		private static final long serialVersionUID = 1L;
		private final transient CostRate.LegacyRateRepair repair;

		private LegacyRateFieldEdit(NodeModel model, Field field, Node node, Object source,
				Object value, Object oldValue, FieldContext context, CostRate.LegacyRateRepair repair) {
			super(model, field, node, source, value, oldValue, context, repair);
			this.repair = repair;
		}

		@Override public boolean permitsReplay(boolean undo) {
			if (repair == null || node == null) return false;
			return (undo ? repair.undoReplay() : repair.redoReplay()).canApply(node.getImpl(), field.getId());
		}

	}

	private ResourcePool resourceHistoryPool() {
		if (resourcePoolOwner != null) return resourcePoolOwner;
		// A legacy deserialized edit has no transient captured identities; its stored
		// model and row still provide the original pool/row ownership check.
		return model != null && model.getDataFactory() instanceof ResourcePool pool && node != null
			&& node.getImpl() instanceof ResourceImpl ? pool : null;
	}

	private Assignment resourceHistoryAssignment() {
		return assignmentTarget != null ? assignmentTarget
			: model != null && model.getDataFactory() instanceof ResourcePool
				&& node != null && node.getImpl() instanceof Assignment assignment ? assignment : null;
	}

	private ResourcePool assignmentHistoryPool() {
		return assignmentPoolOwner != null ? assignmentPoolOwner
			: resourceHistoryAssignment() != null && model.getDataFactory() instanceof ResourcePool pool ? pool : null;
	}

	@Override public boolean hasResourceFieldHistory() {
		return resourceHistoryPool() != null || resourceHistoryAssignment() != null;
	}

	@Override public boolean permitsResourceFieldReplay() {
		Assignment assignment = resourceHistoryAssignment();
		if (assignment != null)
			return ProjectMutationState.coordinated(() -> {
				ResourcePool pool = assignmentHistoryPool();
				Project owner = assignment.getOwningProject();
				Resource resource = assignment.getResource();
				if (pool == null || model.getDataFactory() != pool || node.getImpl() != assignment
						|| owner == null || (assignmentOwner != null && owner != assignmentOwner)
						|| owner.getResourcePool() != pool || assignment.hasRetiredOwningProject()
						|| (assignmentResource != null && resource != assignmentResource)
						|| !(assignment.getTask() instanceof NormalTask task)
						|| task.getAssignments().stream().noneMatch(member -> member == assignment)) return false;
				// A sentinel has no ordinary pool membership; its task ownership is authoritative.
				if (resource == ResourceImpl.getUnassignedInstance()) return true;
				return resource instanceof ResourceImpl row
					&& ResourceFieldHistoryOwnership.permitsPoolMembership(pool, row)
					&& row.getAssignments().stream().anyMatch(member -> member == assignment);
			});
		ResourcePool pool = resourceHistoryPool();
		if (pool == null) return true;
		return ProjectMutationState.coordinated(() -> {
			ResourceImpl resource = resourceTarget != null ? resourceTarget
				: node.getImpl() instanceof ResourceImpl row ? row : null;
			return resource != null && node.getImpl() == resource && model.getDataFactory() == pool
				&& ResourceFieldHistoryOwnership.permitsPoolMembership(pool, resource);
		});
	}

	@Override public boolean whollyDetachedFrom(ResourcePool previous) {
		return previous != null && (resourceHistoryPool() == previous || assignmentHistoryPool() == previous)
			&& !permitsResourceFieldReplay();
	}

	public boolean canRedo() {
		return super.canRedo();
	}
	public boolean canUndo() {
		return super.canUndo();
	}
	public String getPresentationName() {
		return "ModelField(id=" + field.getId() + ", node=" + node + ", value=" + value + ", oldValue=" + oldValue + ")";
		
		
	}
	protected void replay(boolean undo) throws FieldParseException {
		model.setFieldValue(field,node,source,undo ? oldValue : value,context,NodeModel.EVENT);
	}
	public void redo() throws CannotRedoException {
		if (!permitsResourceFieldReplay()) throw new CannotRedoException();
		if (legacyRateRepair != null) {
			if (!canRedo()) throw new CannotRedoException();
			try { model.setFieldValue(field,node,source,legacyRateRepair.redoReplay(),context,NodeModel.EVENT); }
			catch (FieldParseException failure) {
				CannotRedoException refused = new CannotRedoException();
				refused.initCause(failure);
				throw refused;
			}
			super.redo();
			return;
		}
		super.redo();
		try {
			replay(false);
		} catch (FieldParseException e) {
			logger.log(Level.WARNING, "Failed to redo model field edit", e);
			// The history must not move past a step that could not be applied (#3357).
			CannotRedoException refused = new CannotRedoException();
			refused.initCause(e);
			throw refused;
		}
	}
	public void undo() throws CannotUndoException {
		if (!permitsResourceFieldReplay()) throw new CannotUndoException();
		if (legacyRateRepair != null) {
			if (!canUndo()) throw new CannotUndoException();
			try { model.setFieldValue(field,node,source,legacyRateRepair.undoReplay(),context,NodeModel.EVENT); }
			catch (FieldParseException failure) {
				CannotUndoException refused = new CannotUndoException();
				refused.initCause(failure);
				throw refused;
			}
			super.undo();
			return;
		}
		super.undo();
		try {
			replay(true);
		} catch (FieldParseException e) {
			logger.log(Level.WARNING, "Failed to undo model field edit", e);
			// The history must not move past a step that could not be applied (#3357).
			CannotUndoException refused = new CannotUndoException();
			refused.initCause(e);
			throw refused;
		}
	}
}
