/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.ui.dialog.util.ComponentFactory;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.undo.UndoController;

/** Shared task/resource information drafts: option flags and ordinary resource text stay private until OK.
 * Never undo an already-published model edit merely to remove typing belonging to this dialog. */
final class ResourceInformationTextDrafts {
	private static final Set<String> TEXT = Set.of("Field.name","Field.notes","Field.initials","Field.group",
		"Field.emailAddress","Field.rbsCode","Field.materialLabel");
	private static ResourcePool poolOf(Object owner) { return owner instanceof com.microproject.model.resource.ResourceImpl r ? r.getResourcePool() : null; }
	private static com.microproject.node.model.NodeModel outlineOf(Object owner) {
        if (owner instanceof com.microproject.model.task.Task task && task.getProject() != null) return task.getProject().getTaskOutline();
        var pool = poolOf(owner);
        return pool == null ? null : pool.getResourceOutline();
    }
    private record Pending(Object owner, com.microproject.node.model.NodeModel outline, Field field, FieldContext context, Object before, Object next) {
		FieldComponentMap exactTarget() { return new FieldComponentMap(owner,context); }
		boolean current(Object live) {
			return live == owner && outlineOf(owner) == outline && outline.search(owner) != null && outline.search(owner).getImpl() == owner
				&& !field.isReadOnly(exactTarget(),context)
				&& Objects.equals(before,field.getValue(exactTarget(),context));
		}
	}
	private final LinkedHashMap<String,Pending> edits=new LinkedHashMap<>();
	static Set<String> fieldIds() { return TEXT; }
	boolean supports(Field field,Object target) { return target instanceof Resource r && poolOf(r) != null && TEXT.contains(field.getId()); }
	boolean changed() { return !edits.isEmpty(); }
	void clear() { edits.clear(); }
	boolean stage(Object owner,Field field,FieldContext context,Object displayedBefore,Object value) throws FieldParseException {
		boolean flag = (owner instanceof com.microproject.model.task.Task || owner instanceof Resource)
                && value instanceof Boolean && field.isBoolean() && outlineOf(owner)!=null;
        if (!flag && !supports(field,owner)) return false;
		var ref=new FieldComponentMap(owner,context);
		if (field.isReadOnly(ref,context)) throw new FieldParseException(field.syntaxErrorForField());
		field.validateValue(value,context);
		var previous=edits.get(field.getId());
		if (previous != null && previous.owner != owner) throw new FieldParseException(field.syntaxErrorForField());
		Object baseline=previous==null ? field.getValue(ref,context) : previous.before;
		if (previous==null && !Objects.equals(Objects.toString(displayedBefore,""),Objects.toString(baseline,"")))
			throw new FieldParseException(com.microproject.i18n.Messages.getString("InformationDialog.DraftConflict"));
		if (Objects.equals(Objects.toString(baseline,""),Objects.toString(value,""))) edits.remove(field.getId());
		else edits.put(field.getId(),new Pending(owner,outlineOf(owner),field,context,baseline,value));
		return true;
	}
	void restore(List<FieldComponentMap> maps) {
		for (var pending : edits.values()) for (var map : maps) {
			if (map.getObject()!=pending.owner) continue;
			var component=map.existingComponent(pending.field.getId());
			if (component==null) continue;
			if (component instanceof javax.swing.JCheckBox checkbox && pending.next instanceof Boolean selected)
                checkbox.setSelected(selected);
            else if (pending.next instanceof String text) ComponentFactory.restoreDraftText(component,text);
		}
	}
	private static final String NAME="Field.name";
	private static final String INITIALS="Field.initials";
	/** The name setter fills blank initials without an edit of its own. Fill them first as an edit of
	 *  this session, so one Undo restores the blank initials and the name, in that order (#2492). */
	private static boolean fillBlankInitials(Resource owner,com.microproject.node.model.NodeModel outline,
			com.microproject.node.Node node,Object source,FieldContext context,String name) throws FieldParseException {
		String current=owner.getInitials();
		if ((current!=null && !current.isEmpty()) || name==null || name.isEmpty()) return true;
		Field initials=com.microproject.configuration.Configuration.getFieldFromId(INITIALS);
		if (initials==null) return false;
		String filled=name.substring(0,1);
		outline.setFieldValue(initials,node,source,filled,context,com.microproject.node.model.NodeModel.NORMAL);
		return Objects.equals(owner.getInitials(),filled);
	}
	boolean accept(Object owner, Object source, java.util.function.BooleanSupplier stillAdmitted) {
		return accept(owner,source,stillAdmitted,source instanceof InformationDialog dialog ? dialog.currentEditSession() : null);
    }
    boolean accept(Object owner,Object source,java.util.function.BooleanSupplier stillAdmitted,UndoController.Session outer) {
        if (edits.isEmpty()) return true;
        var outline=outlineOf(owner);
		if (outline==null || outline.getDataFactory()==null || outline.getDataFactory().getUndoController()==null) return false;
		var history=outline.getDataFactory().getUndoController();
		// Name last: a name typed over blank initials fills them, so staged initials go first (#2492).
		var batch=edits.values().stream().sorted(java.util.Comparator.comparing(p -> NAME.equals(p.field.getId()))).toList();
		Object token=new Object();
		var session=history.beginSession(token);
		UndoController.enterDialogEditScope(token);
		try {
			boolean applied=ProjectMutationState.coordinated(() -> {
				if (!stillAdmitted.getAsBoolean() || batch.stream().anyMatch(p -> !p.current(owner))) return false;

				var node=outline.search(owner);
				if (node==null || node.getImpl()!=owner) return false;
				try {
					for (var pending:batch) {
						if (!stillAdmitted.getAsBoolean() || !pending.current(owner)) return false;
						if (owner instanceof Resource resource && NAME.equals(pending.field.getId()) && !edits.containsKey(INITIALS)
								&& !fillBlankInitials(resource,outline,node,source,pending.context,(String)pending.next)) return false;
						// The same pool-owned node-model operation used by the resource sheet. It owns
						// revision, notifications, Undo and all projects sharing this pool.
						outline.setFieldValue(pending.field,node,source,pending.next,pending.context,
							com.microproject.node.model.NodeModel.NORMAL);
						if (!Objects.equals(pending.field.getValue(pending.exactTarget(),pending.context),pending.next)) return false;
					}
					return true;
				} catch (FieldParseException rejected) { return false; }
			});
			// ResourceFieldMutationService may publish edits only after the outer coordinator
			// releases. Keep our tiny owner scope alive until normal Undo publication completes.
			if (applied) {
				session.commitInto(outer);
				clear();
			} else session.rollback();
			return applied;
		} catch (RuntimeException failure) {
			session.rollback(); throw failure;
		} finally { UndoController.exitDialogEditScope(); }
	}
}
